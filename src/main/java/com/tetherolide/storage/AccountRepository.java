package com.tetherolide.storage;

import com.tetherolide.domain.Ids;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
// The account state codec reuses the project's streaming JSON helper so the
// metadata object keeps its existing shape and no new dependency is added.
import com.tetherolide.provider.Json;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Stores provider accounts and the models discovered for each account. */
public final class AccountRepository {

    private static final String STATE_LAST_ERROR_KIND = "lastErrorKind";
    private static final String STATE_LAST_ERROR_AT = "lastErrorAt";
    private static final String STATE_LAST_SUCCESS_AT = "lastSuccessAt";
    private static final String STATE_QUOTA_NOTE = "quotaNote";
    private static final String STATE_AUTH_ERROR_KIND = "authErrorKind";
    private static final String STATE_AUTH_ERROR_AT = "authErrorAt";
    private static final String STATE_AUTH_REFRESH_AT = "authRefreshAt";

    private final Database database;

    public AccountRepository(Database database) {
        this.database = database;
    }

    public void save(ProviderAccount account) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO provider_accounts (id, provider_id, display_name, auth_type, "
                    + "endpoint_id, endpoint, credential_ref, metadata_json, created_at, updated_at) "
                    + "KEY(id) VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(account.getId()));
                statement.setString(2, account.getProviderId());
                statement.setString(3, account.getDisplayName());
                statement.setString(4, account.getAuthType());
                statement.setString(5, account.getEndpoint());
                statement.setString(6, account.getCredentialRef());
                statement.setString(7, metadataWithState(account));
                statement.setLong(8, account.getCreatedAt());
                statement.setLong(9, account.getUpdatedAt());
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save provider account " + account.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public List<ProviderAccount> list() {
        ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, provider_id, display_name, auth_type, endpoint, credential_ref, "
                    + "metadata_json, created_at, updated_at FROM provider_accounts "
                    + "ORDER BY updated_at DESC, id");
            try {
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    accounts.add(this.readAccount(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list provider accounts", error);
        } finally {
            this.closeQuietly(connection);
        }
        return accounts;
    }

    public ProviderAccount find(UUID id) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, provider_id, display_name, auth_type, endpoint, credential_ref, "
                    + "metadata_json, created_at, updated_at FROM provider_accounts WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return this.readAccount(result);
                }
            } finally {
                statement.close();
            }
            return null;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read provider account " + id, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public void delete(UUID id) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();
            String accountKey = Ids.text(id);
            PreparedStatement endpoints = JdbcSupport.prepare(connection,
                    "DELETE FROM provider_endpoints WHERE account_id = ?");
            try {
                endpoints.setBytes(1, StorageIds.toBytes(id));
                endpoints.executeUpdate();
            } finally {
                endpoints.close();
            }
            PreparedStatement models = JdbcSupport.prepare(connection,
                    "DELETE FROM model_catalog WHERE account_id = ?");
            try {
                models.setString(1, accountKey);
                models.executeUpdate();
            } finally {
                models.close();
            }
            PreparedStatement accounts = JdbcSupport.prepare(connection,
                    "DELETE FROM provider_accounts WHERE id = ?");
            try {
                accounts.setBytes(1, StorageIds.toBytes(id));
                accounts.executeUpdate();
            } finally {
                accounts.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not delete provider account " + id, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public void saveModel(ModelDescriptor model) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO model_catalog (account_id, id, provider_id, display_name, context_window, "
                    + "streaming, tools, structured_output, reasoning, vision, prompt_caching, "
                    + "streaming_known, tools_known, structured_output_known, reasoning_known, "
                    + "vision_known, prompt_caching_known, unknown_fields_json, metadata_json, "
                    + "audio, video, document, audio_known, video_known, document_known, "
                    + "input_modalities, output_modalities, tokenizer_id, cache_behavior, "
                    + "input_price_per_million, output_price_per_million, pricing_currency, "
                    + "availability_status, metadata_schema_version) "
                    + "KEY(account_id, id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, "
                    + "?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ");
            try {
                ModelCapabilities capabilities = model.getCapabilities();
                if (capabilities == null) {
                    capabilities = new ModelCapabilities();
                }
                statement.setString(1, model.getAccountId());
                statement.setString(2, model.getId());
                statement.setString(3, model.getProviderId());
                statement.setString(4, model.getDisplayName());
                statement.setLong(5, model.getContextWindow());
                statement.setBoolean(6, capabilities.isStreaming());
                statement.setBoolean(7, capabilities.isTools());
                statement.setBoolean(8, capabilities.isStructuredOutput());
                statement.setBoolean(9, capabilities.isReasoning());
                statement.setBoolean(10, capabilities.isVision());
                statement.setBoolean(11, capabilities.isPromptCaching());
                statement.setBoolean(12, capabilities.isStreamingKnown());
                statement.setBoolean(13, capabilities.isToolsKnown());
                statement.setBoolean(14, capabilities.isStructuredOutputKnown());
                statement.setBoolean(15, capabilities.isReasoningKnown());
                statement.setBoolean(16, capabilities.isVisionKnown());
                statement.setBoolean(17, capabilities.isPromptCachingKnown());
                statement.setString(18, capabilities.getUnknownFieldsJson());
                statement.setString(19, model.getMetadataJson());
                statement.setBoolean(20, capabilities.isAudio());
                statement.setBoolean(21, capabilities.isVideo());
                statement.setBoolean(22, capabilities.isDocument());
                statement.setBoolean(23, capabilities.isAudioKnown());
                statement.setBoolean(24, capabilities.isVideoKnown());
                statement.setBoolean(25, capabilities.isDocumentKnown());
                statement.setString(26, model.getInputModalities());
                statement.setString(27, model.getOutputModalities());
                statement.setString(28, model.getTokenizerId());
                statement.setString(29, model.getCacheBehavior());
                statement.setString(30, model.getInputPricePerMillion());
                statement.setString(31, model.getOutputPricePerMillion());
                statement.setString(32, model.getPricingCurrency());
                statement.setString(33, model.getAvailabilityStatus());
                statement.setInt(34, model.getMetadataSchemaVersion());
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save model " + model.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public List<ModelDescriptor> models(UUID accountId) {
        ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
        if (accountId == null) {
            return models;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, provider_id, display_name, context_window, streaming, tools, "
                    + "structured_output, reasoning, vision, prompt_caching, streaming_known, "
                    + "tools_known, structured_output_known, reasoning_known, vision_known, "
                    + "prompt_caching_known, unknown_fields_json, metadata_json, "
                    + "audio, video, document, audio_known, video_known, document_known, "
                    + "input_modalities, output_modalities, tokenizer_id, cache_behavior, "
                    + "input_price_per_million, output_price_per_million, pricing_currency, "
                    + "availability_status, metadata_schema_version "
                    + "FROM model_catalog WHERE account_id = ? ORDER BY id");
            try {
                statement.setString(1, Ids.text(accountId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    models.add(this.readModel(result, accountId));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list models for " + accountId, error);
        } finally {
            this.closeQuietly(connection);
        }
        return models;
    }

    private ProviderAccount readAccount(ResultSet result) throws SQLException {
        ProviderAccount account = new ProviderAccount();
        account.setId(StorageIds.fromBytes(result.getBytes("id")));
        account.setProviderId(result.getString("provider_id"));
        account.setDisplayName(result.getString("display_name"));
        account.setAuthType(result.getString("auth_type"));
        account.setEndpoint(result.getString("endpoint"));
        account.setCredentialRef(result.getString("credential_ref"));
        account.setMetadataJson(result.getString("metadata_json"));
        account.setCreatedAt(result.getLong("created_at"));
        account.setUpdatedAt(result.getLong("updated_at"));
        readState(account, account.getMetadataJson());
        return account;
    }

    private Map<String, String> parseMetadata(String metadataJson) {
        try {
            return Json.object(metadataJson);
        } catch (IOException invalid) {
            return new HashMap<String, String>();
        }
    }

    /** Merges the runtime state into the existing metadata object before writing. */
    private String metadataWithState(ProviderAccount account) {
        Map<String, String> fields = parseMetadata(account.getMetadataJson());
        putText(fields, STATE_LAST_ERROR_KIND, account.getLastErrorKind());
        putNumber(fields, STATE_LAST_ERROR_AT, account.getLastErrorAt());
        putNumber(fields, STATE_LAST_SUCCESS_AT, account.getLastSuccessAt());
        putText(fields, STATE_QUOTA_NOTE, account.getQuotaNote());
        putText(fields, STATE_AUTH_ERROR_KIND, account.getAuthErrorKind());
        putNumber(fields, STATE_AUTH_ERROR_AT, account.getAuthErrorAt());
        putNumber(fields, STATE_AUTH_REFRESH_AT, account.getAuthRefreshAt());
        return Json.stringify(fields);
    }

    private void putText(Map<String, String> fields, String key, String value) {
        if (value == null || value.length() == 0) {
            fields.remove(key);
        } else {
            fields.put(key, value);
        }
    }

    private void putNumber(Map<String, String> fields, String key, long value) {
        if (value <= 0L) {
            fields.remove(key);
        } else {
            fields.put(key, Long.toString(value));
        }
    }

    private void readState(ProviderAccount account, String metadataJson) {
        Map<String, String> fields = parseMetadata(metadataJson);
        account.setLastErrorKind(fields.get(STATE_LAST_ERROR_KIND));
        account.setLastErrorAt(Json.number(fields.get(STATE_LAST_ERROR_AT), 0L));
        account.setLastSuccessAt(Json.number(fields.get(STATE_LAST_SUCCESS_AT), 0L));
        account.setQuotaNote(fields.get(STATE_QUOTA_NOTE));
        account.setAuthErrorKind(fields.get(STATE_AUTH_ERROR_KIND));
        account.setAuthErrorAt(Json.number(fields.get(STATE_AUTH_ERROR_AT), 0L));
        account.setAuthRefreshAt(Json.number(fields.get(STATE_AUTH_REFRESH_AT), 0L));
    }

    private ModelDescriptor readModel(ResultSet result, UUID accountId) throws SQLException {
        ModelCapabilities capabilities = new ModelCapabilities();
        capabilities.setStreaming(result.getBoolean("streaming"));
        capabilities.setTools(result.getBoolean("tools"));
        capabilities.setStructuredOutput(result.getBoolean("structured_output"));
        capabilities.setReasoning(result.getBoolean("reasoning"));
        capabilities.setVision(result.getBoolean("vision"));
        capabilities.setPromptCaching(result.getBoolean("prompt_caching"));
        capabilities.setStreamingKnown(result.getBoolean("streaming_known"));
        capabilities.setToolsKnown(result.getBoolean("tools_known"));
        capabilities.setStructuredOutputKnown(result.getBoolean("structured_output_known"));
        capabilities.setReasoningKnown(result.getBoolean("reasoning_known"));
        capabilities.setVisionKnown(result.getBoolean("vision_known"));
        capabilities.setPromptCachingKnown(result.getBoolean("prompt_caching_known"));
        capabilities.setAudio(result.getBoolean("audio"));
        capabilities.setVideo(result.getBoolean("video"));
        capabilities.setDocument(result.getBoolean("document"));
        capabilities.setAudioKnown(result.getBoolean("audio_known"));
        capabilities.setVideoKnown(result.getBoolean("video_known"));
        capabilities.setDocumentKnown(result.getBoolean("document_known"));
        capabilities.setUnknownFieldsJson(result.getString("unknown_fields_json"));

        ModelDescriptor model = new ModelDescriptor();
        model.setId(result.getString("id"));
        model.setProviderId(result.getString("provider_id"));
        model.setDisplayName(result.getString("display_name"));
        model.setAccountId(Ids.text(accountId));
        model.setContextWindow(result.getLong("context_window"));
        model.setCapabilities(capabilities);
        model.setMetadataJson(result.getString("metadata_json"));
        model.setInputModalities(result.getString("input_modalities"));
        model.setOutputModalities(result.getString("output_modalities"));
        model.setTokenizerId(result.getString("tokenizer_id"));
        model.setCacheBehavior(result.getString("cache_behavior"));
        model.setInputPricePerMillion(result.getString("input_price_per_million"));
        model.setOutputPricePerMillion(result.getString("output_price_per_million"));
        model.setPricingCurrency(result.getString("pricing_currency"));
        model.setAvailabilityStatus(result.getString("availability_status"));
        model.setMetadataSchemaVersion(result.getInt("metadata_schema_version"));
        return model;
    }

    private void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }
}
