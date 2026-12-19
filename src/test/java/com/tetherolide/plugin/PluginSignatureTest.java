package com.tetherolide.plugin;

import java.io.IOException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Base64;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Canonical manifest bytes and Ed25519 signature verification edge cases. */
public final class PluginSignatureTest {

    @Test
    public void canonicalBytesAreStableAcrossOrderWhitespaceAndDefaults() throws Exception {
        PluginManifest explicit = PluginManifest.parse(manifest("1.0.0"));
        PluginManifest reordered = PluginManifest.parse(
            manifest("1.0.0", ManifestOptions.REVERSED));
        PluginManifest omitted = PluginManifest.parse(
            manifest("1.0.0", ManifestOptions.OMIT_DEFAULTS));
        Assertions.assertEquals(PluginSignature.canonicalText(explicit),
            PluginSignature.canonicalText(reordered));
        Assertions.assertEquals(PluginSignature.canonicalText(explicit),
            PluginSignature.canonicalText(omitted));
    }

    @Test
    public void canonicalBytesChangeWhenASignedFieldChanges() throws Exception {
        PluginManifest first = PluginManifest.parse(manifest("1.0.0"));
        PluginManifest second = PluginManifest.parse(manifest("1.0.1"));
        Assertions.assertNotEquals(PluginSignature.canonicalText(first),
            PluginSignature.canonicalText(second));
    }

    @Test
    public void validSignatureIsTrusted() throws Exception {
        PluginManifest manifest = signedManifest(PluginTestSupport.testKey().getPublic());
        Assertions.assertEquals(PluginTrustStatus.SIGNED_TRUSTED,
            PluginSignature.verify(manifest, PluginTestSupport.testKey().getPublic()));
    }

    @Test
    public void unsignedManifestIsReportedAsUnsigned() throws Exception {
        PluginManifest manifest = PluginManifest.parse(manifest("1.0.0"));
        Assertions.assertEquals(PluginTrustStatus.UNSIGNED,
            PluginSignature.verify(manifest, PluginTestSupport.testKey().getPublic()));
    }

    @Test
    public void unknownKeyIsReportedSeparatelyFromInvalidSignature() throws Exception {
        PluginManifest manifest = signedManifest(PluginTestSupport.testKey().getPublic());
        Assertions.assertEquals(PluginTrustStatus.SIGNED_UNKNOWN_KEY,
            PluginSignature.verify(manifest, null));
    }

    @Test
    public void wrongKeyIsRejected() throws Exception {
        PluginManifest manifest = signedManifest(PluginTestSupport.testKey().getPublic());
        KeyPair other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Assertions.assertEquals(PluginTrustStatus.INVALID_SIGNATURE,
            PluginSignature.verify(manifest, other.getPublic()));
    }

    @Test
    public void flippedSignatureByteIsRejected() throws Exception {
        PluginManifest original = signedManifest(PluginTestSupport.testKey().getPublic());
        byte[] signature = Base64.getDecoder().decode(original.getSignatureValue());
        signature[0] = (byte) (signature[0] ^ 0x01);
        String value = Base64.getEncoder().encodeToString(signature);
        PluginManifest tampered = PluginManifest.parse(withSignature(
            manifest("1.0.0"), original.getSignatureKeyId(), value));
        Assertions.assertEquals(PluginTrustStatus.INVALID_SIGNATURE,
            PluginSignature.verify(tampered, PluginTestSupport.testKey().getPublic()));
    }

    @Test
    public void badBase64IsRejected() throws Exception {
        PluginManifest manifest = PluginManifest.parse(withSignature(
            manifest("1.0.0"),
            PluginSignature.keyId(PluginTestSupport.testKey().getPublic()), "not base64!!"));
        Assertions.assertEquals(PluginTrustStatus.INVALID_SIGNATURE,
            PluginSignature.verify(manifest, PluginTestSupport.testKey().getPublic()));
    }

    @Test
    public void wrongSignatureLengthIsRejected() throws Exception {
        byte[] shortSignature = new byte[32];
        PluginManifest manifest = PluginManifest.parse(withSignature(
            manifest("1.0.0"),
            PluginSignature.keyId(PluginTestSupport.testKey().getPublic()),
            Base64.getEncoder().encodeToString(shortSignature)));
        Assertions.assertEquals(PluginTrustStatus.INVALID_SIGNATURE,
            PluginSignature.verify(manifest, PluginTestSupport.testKey().getPublic()));
    }

    @Test
    public void declaredKeyIdMustMatchTheVerificationKey() throws Exception {
        KeyPair other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        PluginManifest manifest = signedManifest(other.getPublic());
        Assertions.assertEquals(PluginTrustStatus.INVALID_SIGNATURE,
            PluginSignature.verify(manifest, PluginTestSupport.testKey().getPublic()));
    }

    @Test
    public void duplicateSignatureObjectIsRejected() throws Exception {
        PluginManifest manifest = signedManifest(PluginTestSupport.testKey().getPublic());
        String twice = withSignature(manifest("1.0.0") + "",
            manifest.getSignatureKeyId(), manifest.getSignatureValue());
        twice = withSignature(twice, manifest.getSignatureKeyId(),
            manifest.getSignatureValue());
        try {
            PluginManifest.parse(twice);
            Assertions.fail("a second signature object must be rejected");
        } catch (IOException error) {
            Assertions.assertTrue(error.getMessage().contains("Duplicate"), error.getMessage());
        }
    }

    @Test
    public void malformedSignatureObjectsAreRejected() throws Exception {
        String base = manifest("1.0.0");
        String keyId = PluginSignature.keyId(PluginTestSupport.testKey().getPublic());
        assertRejected(withRawSignature(base,
            "\"algorithm\":\"ed25519\",\"keyId\":" + PluginJson.quote(keyId)));
        assertRejected(withRawSignature(base,
            "\"algorithm\":\"rsa\",\"keyId\":" + PluginJson.quote(keyId)
                + ",\"value\":\"AAAA\""));
        assertRejected(withRawSignature(base,
            "\"algorithm\":\"ed25519\",\"keyId\":\"abc\",\"value\":\"AAAA\""));
        assertRejected(withRawSignature(base,
            "\"algorithm\":\"ed25519\",\"algorithm\":\"ed25519\",\"keyId\":"
                + PluginJson.quote(keyId) + ",\"value\":\"AAAA\""));
        assertRejected(base.substring(0, base.length() - 1)
            + ",\"signature\":\"text\"}");
    }

    private static void assertRejected(String json) {
        try {
            PluginManifest.parse(json);
            Assertions.fail("malformed signature must be rejected");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().length() > 0);
        }
    }

    private static PluginManifest signedManifest(java.security.PublicKey publicKey)
            throws Exception {
        PluginManifest unsigned = PluginManifest.parse(manifest("1.0.0"));
        byte[] signature = PluginTestSupport.sign(unsigned);
        return PluginManifest.parse(withSignature(manifest("1.0.0"),
            PluginSignature.keyId(publicKey),
            Base64.getEncoder().encodeToString(signature)));
    }

    private static String withSignature(String json, String keyId, String value) {
        return withRawSignature(json, "\"algorithm\":\"ed25519\",\"keyId\":"
            + PluginJson.quote(keyId) + ",\"value\":" + PluginJson.quote(value));
    }

    private static String withRawSignature(String json, String members) {
        return json.substring(0, json.length() - 1)
            + ",\"signature\":{" + members + "}}";
    }

    /**
     * Builds the fixture manifest with the default shape.
     */
    private static String manifest(String version) {
        return manifest(version, ManifestOptions.DECLARED);
    }

    /**
     * Builds the same manifest three ways: fields in declared order, reversed with
     * whitespace, or with every default-valued optional field omitted.
     */
    private static String manifest(String version, ManifestOptions options) {
        ArrayList<String> fields = new ArrayList<String>();
        fields.add("\"id\":\"fixture\"");
        fields.add("\"name\":\"Fixture Plugin\"");
        fields.add("\"version\":" + PluginJson.quote(version));
        fields.add("\"protocolVersion\":\"1\"");
        fields.add("\"capabilities\":[\"tool:echo\",\"tool:search\"]");
        fields.add("\"permissions\":[\"tool:echo\"]");
        fields.add("\"executable\":\"java\"");
        fields.add("\"entrypoint\":\"plugin.bin\"");
        fields.add("\"arguments\":[\"-cp\",\"lib.jar\"]");
        fields.add("\"dependencies\":[\"base@1.0.0\"]");
        fields.add("\"publisher\":\"Tetherolide Tests\"");
        fields.add("\"license\":\"GPL-3.0-only\"");
        fields.add("\"integrity\":" + PluginJson.quote(PluginTestSupport.zeroHash()));
        if (options != ManifestOptions.OMIT_DEFAULTS) {
            fields.add("\"trusted\":false");
            fields.add("\"transport\":\"stdio\"");
            fields.add("\"endpoint\":\"\"");
            fields.add("\"tokenReference\":\"\"");
        }
        boolean reverse = options == ManifestOptions.REVERSED;
        StringBuilder json = new StringBuilder("{");
        for (int index = 0; index < fields.size(); index++) {
            int source = reverse ? fields.size() - 1 - index : index;
            if (index > 0) {
                json.append(reverse ? " ,  " : ",");
            }
            json.append(fields.get(source));
        }
        return json.append('}').toString();
    }

    /** The manifest shapes the canonical-bytes tests compare. */
    private enum ManifestOptions {
        DECLARED, REVERSED, OMIT_DEFAULTS
    }
}
