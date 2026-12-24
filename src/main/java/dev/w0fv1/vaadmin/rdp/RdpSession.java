package dev.w0fv1.vaadmin.rdp;

import java.io.*;
import java.awt.image.BufferedImage;
import java.nio.*;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

public final class RdpSession implements AutoCloseable {
    private final SSLSocket socket;
    private final RdpChannels channels;
    private final DesktopActivation activation;
    private final DesktopImage desktop;
    private final TextClipboard clipboard;
    private final Consumer<String> failure;
    private volatile long revision;
    private volatile boolean closed;

    private RdpSession(SSLSocket socket, RdpChannels channels, DesktopActivation activation,
                       RdpProfile profile, Consumer<String> remoteText, Consumer<String> failure) {
        this.socket = socket;
        this.channels = channels;
        this.activation = activation;
        this.desktop = new DesktopImage(profile.width(), profile.height());
        this.clipboard = new TextClipboard(data -> channels.send(channels.clipboard(), data), remoteText);
        this.failure = failure;
    }

    public static RdpSession connect(RdpProfile profile, String password, SSLContext trust,
                                     Consumer<String> remoteText, Consumer<String> failure) throws Exception {
        SSLSocket socket = RdpTransport.connect(profile, trust);
        String stage = "验证 Windows 登录凭据";
        try {
            new CredSsp(socket).authenticate(profile, password);
            stage = "初始化远程桌面";
            var channels = new RdpChannels(socket);
            channels.join(profile);
            var activation = new DesktopActivation(channels);
            activation.start(profile);
            var session = new RdpSession(socket, channels, activation, profile, remoteText, failure);
            socket.setSoTimeout(0);
            Thread.startVirtualThread(session::readUpdates);
            return session;
        } catch (Exception e) {
            try {
                socket.close();
            } catch (IOException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            throw new RdpTransport.ConnectionFailure(stage, e);
        }
    }

    private void readUpdates() {
        try {
            while (!closed) {
                var message = channels.receive();
                if (message.channel() == 0) {
                    if (desktop.fastPath(message.payload())) revision++;
                } else if (message.channel() == channels.clipboard()) {
                    clipboard.receive(message.payload());
                } else if (message.channel() == channels.global()) {
                    var pdu = ByteBuffer.wrap(message.payload()).order(ByteOrder.LITTLE_ENDIAN);
                    if (pdu.remaining() >= 18 && (pdu.getShort(2) & 15) == 7) {
                        int type = Byte.toUnsignedInt(pdu.get(14));
                        pdu.position(18);
                        if (type == 2 && pdu.remaining() >= 2 && pdu.getShort(18) == 1) {
                            desktop.bitmap(pdu);
                            revision++;
                        } else if (type == 47 && pdu.getInt() != 0) {
                            throw new IOException("Server disconnected the session");
                        }
                    }
                }
            }
        } catch (Exception e) {
            if (!closed) {
                System.getLogger(RdpSession.class.getName()).log(System.Logger.Level.WARNING, "RDP session ended", e);
                failure.accept(e.getMessage() == null ? "Remote session ended" : e.getMessage());
            }
        } finally {
            close();
        }
    }

    public record Frame(long revision, byte[] png) {}

    public Frame frameAfter(long previous) throws IOException {
        long version = revision;
        if (version == previous || version == 0) return null;
        BufferedImage image = desktop.image;
        BufferedImage snapshot = new BufferedImage(image.getColorModel(), image.copyData(null), false, null);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(snapshot, "png", bytes);
        return new Frame(version, bytes.toByteArray());
    }

    public void key(int scanCode, boolean extended, boolean pressed) throws IOException {
        if (scanCode < 1 || scanCode > 127) throw new IllegalArgumentException("Invalid scan code");
        input(4, (extended ? 0x100 : 0) | (pressed ? 0 : 0x8000), scanCode, 0);
    }

    public void pointer(int flags, int x, int y) throws IOException {
        if (x < 0 || x >= desktop.image.getWidth() || y < 0 || y >= desktop.image.getHeight()) return;
        input(0x8001, flags, x, y);
    }

    private void input(int type, int flags, int first, int second) throws IOException {
        activation.data(28, DesktopActivation.buffer(16).putShort((short) 1).putShort((short) 0).putInt(0)
                .putShort((short) type).putShort((short) flags).putShort((short) first).putShort((short) second).array());
    }

    public void pasteShortcut() throws IOException {
        shortcut(42, false, 82, true, true);
    }

    public void copyShortcut(boolean rightControl) throws IOException {
        shortcut(29, rightControl, 46, false, false);
    }

    private void shortcut(int modifier, boolean extendedModifier, int key, boolean extendedKey,
                          boolean releaseModifier) throws IOException {
        int count = releaseModifier ? 4 : 3;
        var events = DesktopActivation.buffer(4 + count * 12).putShort((short) count).putShort((short) 0);
        int timestamp = (int) System.currentTimeMillis();
        for (int i = 0; i < count; i++) {
            boolean isModifier = i == 0 || i == 3;
            boolean extended = isModifier ? extendedModifier : extendedKey;
            int flags = (i < 2 ? 0 : 0x8000) | (extended ? 0x100 : 0);
            events.putInt(timestamp + i).putShort((short) 4).putShort((short) flags)
                    .putShort((short) (isModifier ? modifier : key)).putShort((short) 0);
        }
        activation.data(28, events.array());
    }

    public void offerText(String text) throws IOException {
        try {
            clipboard.offer(text).get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Clipboard interrupted", e);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new IOException("Remote clipboard unavailable", e);
        }
    }

    @Override public void close() {
        closed = true;
        try { socket.close(); } catch (IOException ignored) {}
    }
}
