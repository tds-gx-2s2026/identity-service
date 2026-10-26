package com.udesax.identity_service.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.List;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.Test;

/**
 * La imagen confía solo en las CA de RDS de us-east-2 para conectarse con
 * {@code sslmode=verify-full} (tds-gx-2s2026/udesa-x#254). La instancia usa
 * {@code rds-ca-rsa4096-g1}.
 */
class RdsCaBundleTest {

    private static final Path BUNDLE = Path.of("config/rds/us-east-2-bundle.pem");

    @Test
    void includesTheCurrentRootOfTheInstance() throws Exception {
        X509Certificate root = certificates().stream()
                .filter(cert -> commonName(cert).equals("Amazon RDS us-east-2 Root CA RSA4096 G1"))
                .findFirst()
                .orElseThrow();

        root.checkValidity();
    }

    @Test
    void trustsOnlyRdsAuthoritiesOfUsEast2() throws Exception {
        assertThat(certificates())
                .isNotEmpty()
                .allSatisfy(cert -> assertThat(commonName(cert)).startsWith("Amazon RDS us-east-2 "));
    }

    private static List<X509Certificate> certificates() throws Exception {
        try (InputStream in = Files.newInputStream(BUNDLE)) {
            return CertificateFactory.getInstance("X.509").generateCertificates(in).stream()
                    .map(X509Certificate.class::cast)
                    .toList();
        }
    }

    private static String commonName(X509Certificate cert) {
        String subject = cert.getSubjectX500Principal().getName(X500Principal.RFC2253);
        for (String part : subject.split(",")) {
            if (part.startsWith("CN=")) {
                return part.substring(3);
            }
        }
        return "";
    }
}
