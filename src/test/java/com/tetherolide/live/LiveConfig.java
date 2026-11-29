package com.tetherolide.live;

import com.tetherolide.security.CredentialStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Reads optional live-provider settings from environment variables only. */
public final class LiveConfig {

    public static final String BASE_URL_VARIABLE = "TETHEROLIDE_LIVE_BASE_URL";
    public static final String MODEL_ID_VARIABLE = "TETHEROLIDE_LIVE_MODEL_ID";
    public static final String CREDENTIAL_REF_VARIABLE = "TETHEROLIDE_LIVE_CREDENTIAL_REF";
    public static final String API_KEY_VARIABLE = "TETHEROLIDE_LIVE_API_KEY";
    public static final int TIMEOUT_SECONDS = 30;

    private static final String BASE_URL = read(BASE_URL_VARIABLE);
    private static final String MODEL_ID = read(MODEL_ID_VARIABLE);
    private static final String CREDENTIAL_REF = read(CREDENTIAL_REF_VARIABLE);
    private static final String API_KEY = read(API_KEY_VARIABLE);

    private LiveConfig() {
    }

    public static boolean isConfigured() {
        return present(BASE_URL) && present(MODEL_ID)
                && present(CREDENTIAL_REF) && present(API_KEY);
    }

    public static String skipMessage() {
        // Only variable names are reported; values must never reach stdout or JUnit reports.
        return "Set " + missingVariables() + " to run live provider compatibility tests";
    }

    public static String baseUrl() {
        return BASE_URL;
    }

    public static String modelId() {
        return MODEL_ID;
    }

    public static String credentialRef() {
        return CREDENTIAL_REF;
    }

    public static CredentialStore newCredentialStore() {
        LocalCredentialStore store = new LocalCredentialStore();
        store.putSecret(CREDENTIAL_REF, API_KEY);
        return store;
    }

    private static String read(String name) {
        String value = System.getenv(name);
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    private static boolean present(String value) {
        return value.length() > 0;
    }

    private static String missingVariables() {
        ArrayList<String> names = new ArrayList<String>();
        if (!present(BASE_URL)) {
            names.add(BASE_URL_VARIABLE);
        }
        if (!present(MODEL_ID)) {
            names.add(MODEL_ID_VARIABLE);
        }
        if (!present(CREDENTIAL_REF)) {
            names.add(CREDENTIAL_REF_VARIABLE);
        }
        if (!present(API_KEY)) {
            names.add(API_KEY_VARIABLE);
        }
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < names.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            text.append(names.get(index));
        }
        return text.toString();
    }

    private static final class LocalCredentialStore implements CredentialStore {

        private final HashMap<String, String> secrets = new HashMap<String, String>();

        void putSecret(String reference, String secret) {
            secrets.put(reference, secret);
        }

        public void store(String reference, String secret) {
            secrets.put(reference, secret);
        }

        public String read(String reference) throws IOException {
            String secret = secrets.get(reference);
            if (secret == null) {
                throw new IOException("Unknown credential reference");
            }
            return secret;
        }

        public void delete(String reference) {
            secrets.remove(reference);
        }

        public List<String> list() {
            return new ArrayList<String>(secrets.keySet());
        }
    }
}
