package com.tetherolide.provider.auth;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Official AWS Signature Version 4 example vectors from the AWS documentation
 * and the AWS SigV4 test suite (get-vanilla, post-vanilla,
 * get-vanilla-query-order-key-case).
 */
public final class AwsSignatureV4Test {

    private static final String ACCESS_KEY = "AKIDEXAMPLE";
    private static final String SECRET_KEY = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY";
    private static final long AMZ_DATE_MILLIS = 1440938160000L;
    private static final String AMZ_DATE = "20150830T123600Z";

    @Test
    public void getVanillaMatchesTheAwsTestSuite() {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Host", "example.amazonaws.com");
        headers.put("X-Amz-Date", AMZ_DATE);
        AwsSignatureV4 signer = new AwsSignatureV4(ACCESS_KEY, SECRET_KEY, "", "us-east-1",
                "service");
        Map<String, String> signed = signer.sign("GET", "https://example.amazonaws.com/",
                headers, new byte[0], AMZ_DATE_MILLIS);
        Assertions.assertEquals("AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/"
                + "us-east-1/service/aws4_request, SignedHeaders=host;x-amz-date, "
                + "Signature=5fa00fa31553b73ebf1942676e86291e8372ff2a2260956d9b8aae1d763fbf31",
                signed.get("Authorization"));
        Assertions.assertEquals(AMZ_DATE, signed.get("x-amz-date"));
        Assertions.assertEquals(AwsSignatureV4.EMPTY_PAYLOAD_HASH,
                signed.get("x-amz-content-sha256"));
    }

    @Test
    public void postVanillaMatchesTheAwsTestSuite() {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Host", "example.amazonaws.com");
        headers.put("X-Amz-Date", AMZ_DATE);
        AwsSignatureV4 signer = new AwsSignatureV4(ACCESS_KEY, SECRET_KEY, "", "us-east-1",
                "service");
        Map<String, String> signed = signer.sign("POST", "https://example.amazonaws.com/",
                headers, new byte[0], AMZ_DATE_MILLIS);
        Assertions.assertEquals("AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/"
                + "us-east-1/service/aws4_request, SignedHeaders=host;x-amz-date, "
                + "Signature=5da7c1a2acd57cee7505fc6676e4e544621c30862966e37dddb68e92efbe5d6b",
                signed.get("Authorization"));
    }

    @Test
    public void queryParametersAreSortedBeforeSigning() {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Host", "example.amazonaws.com");
        headers.put("X-Amz-Date", AMZ_DATE);
        AwsSignatureV4 signer = new AwsSignatureV4(ACCESS_KEY, SECRET_KEY, "", "us-east-1",
                "service");
        Map<String, String> signed = signer.sign("GET",
                "https://example.amazonaws.com/?Param2=value2&Param1=value1",
                headers, new byte[0], AMZ_DATE_MILLIS);
        Assertions.assertEquals("AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/"
                + "us-east-1/service/aws4_request, SignedHeaders=host;x-amz-date, "
                + "Signature=b97d918cfa904a5beff61c982a1b6f458b799221646efd99d3219ec94cdf2500",
                signed.get("Authorization"));
    }

    @Test
    public void iamListUsersMatchesTheAwsDocumentationExample() {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("content-type", "application/x-www-form-urlencoded; charset=utf-8");
        headers.put("x-amz-date", AMZ_DATE);
        AwsSignatureV4 signer = new AwsSignatureV4(ACCESS_KEY, SECRET_KEY, "", "us-east-1",
                "iam");
        Map<String, String> signed = signer.sign("GET",
                "https://iam.amazonaws.com/?Action=ListUsers&Version=2010-05-08",
                headers, new byte[0], AMZ_DATE_MILLIS);
        Assertions.assertEquals("AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/"
                + "us-east-1/iam/aws4_request, SignedHeaders=content-type;host;x-amz-date, "
                + "Signature=5d672d79c15b13162d9279b0855cfba6789a8edb4c82c400e06b5924a6f2b5d7",
                signed.get("Authorization"));
    }

    @Test
    public void signingIsDeterministicAndSessionTokenIsSigned() {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Host", "example.amazonaws.com");
        headers.put("X-Amz-Date", AMZ_DATE);
        AwsSignatureV4 signer = new AwsSignatureV4(ACCESS_KEY, SECRET_KEY, "session-token",
                "us-east-1", "service");
        Map<String, String> first = signer.sign("GET", "https://example.amazonaws.com/",
                headers, new byte[0], AMZ_DATE_MILLIS);
        Map<String, String> second = signer.sign("GET", "https://example.amazonaws.com/",
                headers, new byte[0], AMZ_DATE_MILLIS);
        Assertions.assertEquals(first, second);
        Assertions.assertEquals("session-token", first.get("x-amz-security-token"));
        Assertions.assertTrue(first.get("Authorization").contains(
                "SignedHeaders=host;x-amz-date;x-amz-security-token"));
    }

    @Test
    public void profileMetadataBuildsASignerFromCredentialReferences() throws Exception {
        AuthMemoryCredentialStore store = new AuthMemoryCredentialStore();
        store.store("aws-access", ACCESS_KEY);
        store.store("aws-secret", SECRET_KEY);
        store.store("aws-session", "session-token");
        AwsSigV4Config config = AwsSigV4Config.fromMetadata(
                "{\"signing\":\"aws-sigv4\",\"region\":\"us-east-1\","
                + "\"service\":\"service\",\"accessKeyRef\":\"aws-access\","
                + "\"secretKeyRef\":\"aws-secret\",\"sessionTokenRef\":\"aws-session\"}");
        Assertions.assertTrue(config.isEnabled());
        Assertions.assertEquals("us-east-1", config.getRegion());
        Assertions.assertEquals("service", config.getService());
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Host", "example.amazonaws.com");
        headers.put("X-Amz-Date", AMZ_DATE);
        Map<String, String> signed = config.signer(store).sign("GET",
                "https://example.amazonaws.com/", headers, new byte[0], AMZ_DATE_MILLIS);
        Assertions.assertTrue(signed.get("Authorization").startsWith(
                "AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/20150830/us-east-1/service/aws4_request"));
        Assertions.assertEquals("session-token", signed.get("x-amz-security-token"));
    }

    @Test
    public void absentSigningMetadataIsDisabledAndMissingReferencesFail() throws Exception {
        AwsSigV4Config disabled = AwsSigV4Config.fromMetadata("{\"region\":\"us-east-1\"}");
        Assertions.assertFalse(disabled.isEnabled());
        try {
            disabled.signer(new AuthMemoryCredentialStore());
            Assertions.fail("Expected disabled signing to be rejected");
        } catch (java.io.IOException expected) {
            Assertions.assertFalse(expected.getMessage().contains(SECRET_KEY));
        }
        AwsSigV4Config incomplete = AwsSigV4Config.fromMetadata(
                "{\"signing\":\"aws-sigv4\",\"region\":\"us-east-1\",\"service\":\"service\"}");
        try {
            incomplete.signer(new AuthMemoryCredentialStore());
            Assertions.fail("Expected a missing access key reference to be rejected");
        } catch (java.io.IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("access key"));
        }
    }

    @Test
    public void missingCredentialsAreRejected() {
        try {
            new AwsSignatureV4("", SECRET_KEY, "", "us-east-1", "service");
            Assertions.fail("Expected missing access key to be rejected");
        } catch (IllegalArgumentException expected) {
            Assertions.assertFalse(expected.getMessage().contains(SECRET_KEY));
        }
    }
}
