package dev.w0fv1.vaadmin.rdp;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class RdpTrustTest {
    @Test void reportsThePresentedCertificateWithoutTrustingIt() throws Exception {
        X509Certificate certificate = certificate();
        String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        var challenge = assertThrows(RdpTrust.UnconfirmedCertificate.class,
                () -> new RdpTrust(null).checkServerTrusted(new X509Certificate[]{certificate}, "RSA"));
        assertEquals(fingerprint, challenge.fingerprint());
        assertEquals(challenge, RdpTrust.challenge(new SSLHandshakeException("TLS failure").initCause(challenge)));
    }

    @Test void acceptsOnlyTheApprovedCertificate() throws Exception {
        X509Certificate[] chain = {certificate()};
        byte[] fingerprint = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
        var approved = new RdpTrust(fingerprint);
        assertDoesNotThrow(() -> approved.checkServerTrusted(chain, "RSA"));
        fingerprint[0] ^= 1;
        var wrong = new RdpTrust(fingerprint);
        CertificateException error = assertThrows(CertificateException.class, () -> wrong.checkServerTrusted(chain, "RSA"));
        assertNull(RdpTrust.challenge(error));
    }

    private static X509Certificate certificate() throws Exception {
        var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        Date now = new Date();
        for (var manager : factory.getTrustManagers()) {
            if (manager instanceof X509TrustManager trust) {
                for (X509Certificate certificate : trust.getAcceptedIssuers()) {
                    if (certificate.getNotBefore().before(now) && certificate.getNotAfter().after(now)) {
                        return certificate;
                    }
                }
            }
        }
        throw new IllegalStateException("No valid certificates in the test JVM trust store");
    }
}
