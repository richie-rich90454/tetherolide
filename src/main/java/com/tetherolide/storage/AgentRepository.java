package com.tetherolide.storage;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** JDBC implementation of the agent persistence contract. */
public final class AgentRepository implements AgentStore {

    /** Hard cap per run so artifact storage stays bounded. */
    public static final int MAX_ARTIFACTS_PER_RUN = 128;

    private final Database database;

    public AgentRepository(Database database) {
        this.database = database;
    }

    @Override
    public void saveRun(AgentRun run) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO agent_runs (id, parent_run_id, workspace, provider_account_id, "
                    + "model_id, harness_id, task, state, checkpoint_id, created_at, updated_at, "
                    + "metadata_json) KEY(id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                AgentState state = run.getState();
                if (state == null) {
                    state = AgentState.CREATED;
                }
                statement.setBytes(1, StorageIds.toBytes(run.getId()));
                statement.setBytes(2, StorageIds.toBytes(run.getParentRunId()));
                statement.setString(3, run.getWorkspace());
                statement.setBytes(4, StorageIds.toBytes(run.getProviderAccountId()));
                statement.setString(5, run.getModelId());
                statement.setString(6, run.getHarnessId());
                statement.setString(7, run.getTask());
                statement.setString(8, state.name());
                statement.setBytes(9, StorageIds.toBytes(run.getCheckpointId()));
                statement.setLong(10, run.getCreatedAt());
                statement.setLong(11, run.getUpdatedAt());
                statement.setString(12, run.getMetadataJson());
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save agent run " + run.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    @Override
    public AgentRun loadRun(UUID runId) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, parent_run_id, workspace, provider_account_id, model_id, harness_id, "
                    + "task, state, checkpoint_id, created_at, updated_at, metadata_json "
                    + "FROM agent_runs WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(runId));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return this.readRun(result);
                }
            } finally {
                statement.close();
            }
            return null; // why: no row means no run
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read agent run " + runId, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    @Override
    public List<AgentRun> loadResumableRuns() {
        return loadResumableRuns(Integer.MAX_VALUE);
    }

    /**
     * Returns at most {@code limit} resumable runs in the same order as the unbounded query.
     * A non-positive limit yields an empty list without touching the database.
     */
    public List<AgentRun> loadResumableRuns(int limit) {
        ArrayList<AgentRun> runs = new ArrayList<AgentRun>();
        if (limit <= 0) {
            return runs;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, parent_run_id, workspace, provider_account_id, model_id, harness_id, "
                    + "task, state, checkpoint_id, created_at, updated_at, metadata_json "
                    + "FROM agent_runs "
                    + "WHERE state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED') "
                    + "ORDER BY updated_at DESC, id LIMIT ?");
            try {
                statement.setInt(1, limit);
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    runs.add(this.readRun(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list resumable agent runs", error);
        } finally {
            this.closeQuietly(connection);
        }
        return runs;
    }

    @Override
    public void appendEvent(AgentEvent event) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();

            long nextSequence = 1;
            PreparedStatement lookup = JdbcSupport.prepare(connection,
                    "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM agent_events WHERE run_id = ?");
            try {
                lookup.setBytes(1, StorageIds.toBytes(event.getRunId()));
                ResultSet result = lookup.executeQuery();
                if (result.next()) {
                    nextSequence = result.getLong(1);
                }
            } finally {
                lookup.close();
            }
            event.setSequence(nextSequence);

            PreparedStatement insert = JdbcSupport.prepare(connection,
                    "INSERT INTO agent_events (id, run_id, sequence_no, event_type, event_version, "
                    + "payload_json, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)");
            try {
                insert.setBytes(1, StorageIds.toBytes(event.getId()));
                insert.setBytes(2, StorageIds.toBytes(event.getRunId()));
                insert.setLong(3, event.getSequence());
                insert.setString(4, event.getEventType());
                insert.setInt(5, event.getEventVersion());
                insert.setString(6, event.getPayloadJson());
                insert.setLong(7, event.getCreatedAt());
                insert.executeUpdate();
            } finally {
                insert.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not append agent event " + event.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    @Override
    public List<AgentEvent> loadEvents(UUID runId) {
        ArrayList<AgentEvent> events = new ArrayList<AgentEvent>();
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, run_id, sequence_no, event_type, event_version, payload_json, "
                    + "created_at FROM agent_events WHERE run_id = ? ORDER BY sequence_no");
            try {
                statement.setBytes(1, StorageIds.toBytes(runId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    AgentEvent event = new AgentEvent();
                    event.setId(StorageIds.fromBytes(result.getBytes("id")));
                    event.setRunId(StorageIds.fromBytes(result.getBytes("run_id")));
                    event.setSequence(result.getLong("sequence_no"));
                    event.setEventType(result.getString("event_type"));
                    event.setEventVersion(result.getInt("event_version"));
                    event.setPayloadJson(result.getString("payload_json"));
                    event.setCreatedAt(result.getLong("created_at"));
                    events.add(event);
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read events for " + runId, error);
        } finally {
            this.closeQuietly(connection);
        }
        return events;
    }

    @Override
    public boolean saveArtifact(Artifact artifact) {
        if (artifact == null || artifact.getRunId() == null) {
            return false;
        }
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();
            PreparedStatement count = JdbcSupport.prepare(connection,
                    "SELECT COUNT(*) FROM agent_artifacts WHERE run_id = ?");
            long existing = 0;
            try {
                count.setBytes(1, StorageIds.toBytes(artifact.getRunId()));
                ResultSet result = count.executeQuery();
                if (result.next()) {
                    existing = result.getLong(1);
                }
            } finally {
                count.close();
            }
            if (existing >= MAX_ARTIFACTS_PER_RUN) {
                transaction.rollback();
                return false;
            }
            PreparedStatement insert = JdbcSupport.prepare(connection,
                    "INSERT INTO agent_artifacts (id, run_id, artifact_type, name, storage_key, "
                    + "media_type, size_bytes, sha256, metadata_json, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                insert.setBytes(1, StorageIds.toBytes(artifact.getId()));
                insert.setBytes(2, StorageIds.toBytes(artifact.getRunId()));
                insert.setString(3, artifact.getArtifactType());
                insert.setString(4, artifact.getName());
                insert.setString(5, artifact.getStorageKey());
                insert.setString(6, artifact.getMediaType());
                insert.setLong(7, artifact.getSizeBytes());
                insert.setBytes(8, artifact.getSha256());
                insert.setString(9, artifact.getMetadataJson());
                insert.setLong(10, artifact.getCreatedAt());
                insert.executeUpdate();
            } finally {
                insert.close();
            }
            transaction.commit();
            return true;
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save artifact " + artifact.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    @Override
    public List<Artifact> loadArtifacts(UUID runId, int limit) {
        ArrayList<Artifact> artifacts = new ArrayList<Artifact>();
        if (runId == null || limit <= 0) {
            return artifacts;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, run_id, artifact_type, name, storage_key, media_type, "
                    + "size_bytes, sha256, metadata_json, created_at FROM agent_artifacts "
                    + "WHERE run_id = ? ORDER BY created_at, id LIMIT ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(runId));
                statement.setInt(2, limit);
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    Artifact artifact = new Artifact();
                    artifact.setId(StorageIds.fromBytes(result.getBytes("id")));
                    artifact.setRunId(StorageIds.fromBytes(result.getBytes("run_id")));
                    artifact.setArtifactType(result.getString("artifact_type"));
                    artifact.setName(result.getString("name"));
                    artifact.setStorageKey(result.getString("storage_key"));
                    artifact.setMediaType(result.getString("media_type"));
                    artifact.setSizeBytes(result.getLong("size_bytes"));
                    artifact.setSha256(result.getBytes("sha256"));
                    artifact.setMetadataJson(result.getString("metadata_json"));
                    artifact.setCreatedAt(result.getLong("created_at"));
                    artifacts.add(artifact);
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read artifacts for " + runId, error);
        } finally {
            this.closeQuietly(connection);
        }
        return artifacts;
    }

    @Override
    public void saveCheckpoint(Checkpoint checkpoint) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();

            String idempotencyKey = checkpoint.getIdempotencyKey();
            if (idempotencyKey != null && idempotencyKey.length() > 0
                    && mergeCheckpoint(connection, checkpoint, idempotencyKey)) {
                updateRunCheckpoint(connection, checkpoint);
                transaction.commit();
                return;
            }

            long nextSequence = nextCheckpointSequence(connection, checkpoint);
            checkpoint.setSequence(nextSequence);

            insertCheckpoint(connection, checkpoint, idempotencyKey);

            updateRunCheckpoint(connection, checkpoint);
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save checkpoint " + checkpoint.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private long nextCheckpointSequence(Connection connection, Checkpoint checkpoint)
            throws SQLException {
        long nextSequence = 1;
        PreparedStatement lookup = JdbcSupport.prepare(connection,
                "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM agent_checkpoints WHERE run_id = ?");
        try {
            lookup.setBytes(1, StorageIds.toBytes(checkpoint.getRunId()));
            ResultSet result = lookup.executeQuery();
            if (result.next()) {
                nextSequence = result.getLong(1);
            }
        } finally {
            lookup.close();
        }
        return nextSequence;
    }

    private void insertCheckpoint(Connection connection, Checkpoint checkpoint,
            String idempotencyKey) throws SQLException {
        PreparedStatement insert = JdbcSupport.prepare(connection,
                "INSERT INTO agent_checkpoints (id, run_id, sequence_no, state_json, "
                + "idempotency_key, created_at) VALUES (?, ?, ?, ?, ?, ?)");
        try {
            insert.setBytes(1, StorageIds.toBytes(checkpoint.getId()));
            insert.setBytes(2, StorageIds.toBytes(checkpoint.getRunId()));
            insert.setLong(3, checkpoint.getSequence());
            insert.setString(4, checkpoint.getStateJson());
            // Empty means "not idempotent"; NULL keeps such rows distinct under the unique index.
            insert.setString(5, idempotencyKey == null || idempotencyKey.length() == 0
                ? null : idempotencyKey);
            insert.setLong(6, checkpoint.getCreatedAt());
            insert.executeUpdate();
        } catch (SQLException conflict) {
            // A concurrent writer inserted the same key first; fold into that row instead.
            if (idempotencyKey == null || idempotencyKey.length() == 0
                    || !mergeCheckpoint(connection, checkpoint, idempotencyKey)) {
                throw conflict;
            }
        } finally {
            insert.close();
        }
    }

    @Override
    public Checkpoint loadLatestCheckpoint(UUID runId) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, run_id, sequence_no, state_json, idempotency_key, created_at "
                    + "FROM agent_checkpoints WHERE run_id = ? ORDER BY sequence_no DESC LIMIT 1");
            try {
                statement.setBytes(1, StorageIds.toBytes(runId));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    Checkpoint checkpoint = new Checkpoint();
                    checkpoint.setId(StorageIds.fromBytes(result.getBytes("id")));
                    checkpoint.setRunId(StorageIds.fromBytes(result.getBytes("run_id")));
                    checkpoint.setSequence(result.getLong("sequence_no"));
                    checkpoint.setStateJson(result.getString("state_json"));
                    checkpoint.setIdempotencyKey(result.getString("idempotency_key"));
                    checkpoint.setCreatedAt(result.getLong("created_at"));
                    return checkpoint;
                }
            } finally {
                statement.close();
            }
            return null; // why: no row means no event
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read latest checkpoint for " + runId, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    /**
     * Reuses an existing checkpoint row with the same idempotency key instead of
     * inserting a new sequence. Returns true when a row was merged.
     */
    private boolean mergeCheckpoint(Connection connection, Checkpoint checkpoint,
                                    String idempotencyKey) throws SQLException {
        UUID existingId = null;
        long existingSequence = 0;
        PreparedStatement lookup = JdbcSupport.prepare(connection,
                "SELECT id, sequence_no FROM agent_checkpoints WHERE run_id = ? "
                + "AND idempotency_key = ? ORDER BY sequence_no DESC LIMIT 1");
        try {
            lookup.setBytes(1, StorageIds.toBytes(checkpoint.getRunId()));
            lookup.setString(2, idempotencyKey);
            ResultSet result = lookup.executeQuery();
            if (result.next()) {
                existingId = StorageIds.fromBytes(result.getBytes("id"));
                existingSequence = result.getLong("sequence_no");
            }
        } finally {
            lookup.close();
        }
        if (existingId == null) {
            return false;
        }
        checkpoint.setId(existingId);
        checkpoint.setSequence(existingSequence);
        PreparedStatement update = JdbcSupport.prepare(connection,
                "UPDATE agent_checkpoints SET state_json = ?, created_at = ? WHERE id = ?");
        try {
            update.setString(1, checkpoint.getStateJson());
            update.setLong(2, checkpoint.getCreatedAt());
            update.setBytes(3, StorageIds.toBytes(existingId));
            update.executeUpdate();
        } finally {
            update.close();
        }
        return true;
    }

    private void updateRunCheckpoint(Connection connection, Checkpoint checkpoint)
            throws SQLException {
        PreparedStatement update = JdbcSupport.prepare(connection,
                "UPDATE agent_runs SET checkpoint_id = ?, updated_at = ? WHERE id = ?");
        try {
            update.setBytes(1, StorageIds.toBytes(checkpoint.getId()));
            update.setLong(2, checkpoint.getCreatedAt());
            update.setBytes(3, StorageIds.toBytes(checkpoint.getRunId()));
            update.executeUpdate();
        } finally {
            update.close();
        }
    }

    private AgentRun readRun(ResultSet result) throws SQLException {
        AgentRun run = new AgentRun();
        run.setId(StorageIds.fromBytes(result.getBytes("id")));
        run.setParentRunId(StorageIds.fromBytes(result.getBytes("parent_run_id")));
        run.setWorkspace(result.getString("workspace"));
        run.setProviderAccountId(StorageIds.fromBytes(result.getBytes("provider_account_id")));
        run.setModelId(result.getString("model_id"));
        run.setHarnessId(result.getString("harness_id"));
        run.setTask(result.getString("task"));
        String state = result.getString("state");
        if (state != null && state.length() > 0) {
            run.setState(AgentState.valueOf(state));
        }
        run.setCheckpointId(StorageIds.fromBytes(result.getBytes("checkpoint_id")));
        run.setCreatedAt(result.getLong("created_at"));
        run.setUpdatedAt(result.getLong("updated_at"));
        run.setMetadataJson(result.getString("metadata_json"));
        return run;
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
