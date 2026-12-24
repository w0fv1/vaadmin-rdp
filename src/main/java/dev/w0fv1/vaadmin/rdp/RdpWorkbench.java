package dev.w0fv1.vaadmin.rdp;

import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.server.streams.UploadHandler;
import java.security.GeneralSecurityException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

public final class RdpWorkbench extends VerticalLayout {
    private final TextField host = new TextField("IP 或主机名");
    private final IntegerField port = new IntegerField("端口");
    private final TextField user = new TextField("用户名");
    private final PasswordField password = new PasswordField("密码");
    private final TextField domain = new TextField("域名（可选）");
    private final RdpViewer viewer = new RdpViewer();
    private final Span notice = new Span();
    private final Map<Endpoint, String> manualTrust = new HashMap<>();
    private Dialog certificatePrompt;
    private int width = 1280;
    private int height = 800;

    public RdpWorkbench() {
        configureHostField(host);
        port.setValue(3389);
        port.setMin(1);
        port.setMax(65535);
        var fields = new HorizontalLayout(host, port, user, password, domain);
        fields.setWrap(true);
        var upload = new Upload(UploadHandler.inMemory((metadata, bytes) -> {
            try {
                loadProfile(RdpProfile.parse(bytes));
                notice.setText("已导入 .rdp");
            } catch (IllegalArgumentException e) { notice.setText(e.getMessage()); }
        }));
        upload.setMaxFileSize(1024 * 1024);
        upload.setMaxFiles(1);
        upload.setAcceptedFileExtensions(".rdp");
        upload.setUploadButton(new Button("导入 .rdp"));
        upload.setDropAllowed(false);
        var actions = new HorizontalLayout(upload, new Button("连接", e -> connect()),
                new Button("断开", e -> disconnect()));
        add(fields, actions, notice, viewer);
        setWidthFull();
    }

    public static void configureHostField(TextField field) {
        field.setValueChangeMode(ValueChangeMode.EAGER);
        field.addValueChangeListener(event -> {
            if (!event.isFromClient()) return;
            String cleaned = RdpProfile.cleanHostInput(event.getValue());
            if (!cleaned.equals(event.getValue())) field.setValue(cleaned);
        });
    }

    private void connect() {
        try {
            if (port.isEmpty() || user.isEmpty() || password.isEmpty()) {
                notice.setText("请填写端口、用户名和密码。");
                return;
            }
            var profile = new RdpProfile(host.getValue(), port.getValue(), user.getValue(),
                    domain.getValue(), width, height);
            connect(profile, password.getValue(), null);
        } catch (IllegalArgumentException e) { notice.setText(e.getMessage()); }
    }

    public void connect(RdpProfile profile, String secret, String sha256) {
        var endpoint = new Endpoint(profile.host().toLowerCase(Locale.ROOT), profile.port());
        String known = sha256 == null || sha256.isBlank() ? manualTrust.get(endpoint) : sha256;
        connect(profile, secret, known, approved -> manualTrust.put(endpoint, approved));
    }

    public void connect(RdpProfile profile, String secret, String sha256, Consumer<String> rememberCertificate) {
        connectWithCertificateResult(profile, secret, sha256, approved -> {
            rememberCertificate.accept(approved);
            return null;
        });
    }

    public void connectWithCertificateResult(RdpProfile profile, String secret, String sha256, Function<String, String> rememberCertificate) {
        dismissCertificatePrompt();
        loadProfile(profile);
        notice.setText("");
        try {
            if (sha256 == null || sha256.isBlank()) {
                viewer.connect(profile, secret, RdpTrust.discoveryContext(),
                        presented -> confirmCertificate(profile, secret, presented, rememberCertificate));
            } else {
                viewer.connect(profile, secret, RdpTrust.context(sha256));
            }
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            notice.setText(e.getMessage());
        }
    }

    private void confirmCertificate(RdpProfile profile, String secret, String sha256, Function<String, String> rememberCertificate) {
        var dialog = new Dialog("确认服务器证书");
        dialog.setCloseOnEsc(false);
        dialog.setCloseOnOutsideClick(false);
        var certificate = new TextField("SHA-256 指纹");
        certificate.setValue(sha256);
        certificate.setReadOnly(true);
        certificate.setWidthFull();
        String address = profile.host().contains(":") ? "[" + profile.host() + "]" : profile.host();
        dialog.add(new Span(address + ":" + profile.port()), certificate);
        dialog.setWidth("44rem");
        dialog.setMaxWidth("calc(100vw - 2rem)");
        dialog.getFooter().add(new Button("取消", e -> {
            if (certificatePrompt == dialog) disconnect();
        }), new Button("确认并连接", e -> {
            if (certificatePrompt != dialog || !isAttached()) return;
            try {
                String error = rememberCertificate.apply(sha256);
                if (error != null) {
                    disconnect();
                    notice.setText(error);
                    return;
                }
                connectWithCertificateResult(profile, secret, sha256, rememberCertificate);
            } catch (RuntimeException failure) {
                disconnect();
                notice.setText("无法保存服务器证书，请刷新后重试");
            }
        }));
        certificatePrompt = dialog;
        add(dialog);
        dialog.open();
    }

    public void disconnect() {
        dismissCertificatePrompt();
        viewer.disconnect();
    }

    private void dismissCertificatePrompt() {
        if (certificatePrompt == null) return;
        Dialog pending = certificatePrompt;
        certificatePrompt = null;
        pending.close();
        remove(pending);
    }

    @Override protected void onDetach(DetachEvent event) {
        dismissCertificatePrompt();
        super.onDetach(event);
    }

    private void loadProfile(RdpProfile profile) {
        host.setValue(profile.host());
        port.setValue(profile.port());
        user.setValue(profile.username());
        domain.setValue(profile.domain() == null ? "" : profile.domain());
        password.clear();
        width = profile.width();
        height = profile.height();
    }

    private record Endpoint(String host, int port) {}
}
