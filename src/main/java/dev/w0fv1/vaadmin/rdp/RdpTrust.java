package dev.w0fv1.vaadmin.rdp;

import java.net.Socket;
import java.security.*;
import java.security.cert.*;
import java.util.HexFormat;
import javax.net.ssl.*;

public final class RdpTrust extends X509ExtendedTrustManager {
    private final byte[] fingerprint;
    RdpTrust(byte[] fingerprint) { this.fingerprint = fingerprint; }

    public static SSLContext context(String sha256) throws GeneralSecurityException {
        if (sha256 == null || sha256.isBlank()) return SSLContext.getDefault();
        byte[] value = HexFormat.of().parseHex(sha256.strip().replace(":", ""));
        if (value.length != 32) throw new IllegalArgumentException("SHA-256 指纹应为 64 个十六进制字符");
        return contextFor(value);
    }

    static SSLContext discoveryContext() throws GeneralSecurityException {
        return contextFor(null);
    }

    private static SSLContext contextFor(byte[] value) throws GeneralSecurityException {
        var context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[]{new RdpTrust(value)}, null);
        return context;
    }

    static final class UnconfirmedCertificate extends CertificateException {
        private final String fingerprint;

        private UnconfirmedCertificate(byte[] fingerprint) {
            super("请确认 RDP 服务器证书");
            this.fingerprint = HexFormat.of().formatHex(fingerprint);
        }

        String fingerprint() { return fingerprint; }
    }

    static final class CertificateMismatch extends CertificateException {}

    static UnconfirmedCertificate challenge(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnconfirmedCertificate challenge) return challenge;
        }
        return null;
    }

    @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        if (chain == null || chain.length == 0) throw new CertificateException("Missing RDP server certificate");
        chain[0].checkValidity();
        try {
            byte[] presented = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
            if (fingerprint == null) throw new UnconfirmedCertificate(presented);
            if (!MessageDigest.isEqual(fingerprint, presented)) {
                throw new CertificateMismatch();
            }
        } catch (NoSuchAlgorithmException e) { throw new CertificateException(e); }
    }

    @Override public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
        checkServerTrusted(chain, authType);
    }
    @Override public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
        checkServerTrusted(chain, authType);
    }
    @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        throw new CertificateException("RDP client trust manager");
    }
    @Override public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
        checkClientTrusted(chain, authType);
    }
    @Override public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
        checkClientTrusted(chain, authType);
    }
    @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
}
