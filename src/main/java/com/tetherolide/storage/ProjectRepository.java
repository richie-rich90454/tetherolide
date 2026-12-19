package com.tetherolide.storage;

import com.tetherolide.domain.Project;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Stores named projects and their workspace root paths. */
public final class ProjectRepository {

    private static final String COLUMNS =
        "id, name, root_path, description, metadata_json, created_at, updated_at";

    private final Database database;

    public ProjectRepository(Database database) {
        this.database = database;
    }

    public void save(Project project) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO projects (id, name, root_path, description, metadata_json, "
                    + "created_at, updated_at) KEY(id) VALUES (?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(project.getId()));
                statement.setString(2, project.getName());
                statement.setString(3, project.getRootPath());
                statement.setString(4, project.getDescription());
                statement.setString(5, project.getMetadataJson());
                statement.setLong(6, project.getCreatedAt());
                statement.setLong(7, project.getUpdatedAt());
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save project " + project.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public Project find(UUID id) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT " + COLUMNS + " FROM projects WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return this.readProject(result);
                }
            } finally {
                statement.close();
            }
            return null; // why: no row means no project
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read project " + id, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public List<Project> list(int limit, int offset) {
        ArrayList<Project> projects = new ArrayList<Project>();
        if (limit <= 0) {
            return projects;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT " + COLUMNS + " FROM projects ORDER BY updated_at DESC, id "
                    + "LIMIT ? OFFSET ?");
            try {
                statement.setInt(1, limit);
                statement.setInt(2, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    projects.add(this.readProject(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list projects", error);
        } finally {
            this.closeQuietly(connection);
        }
        return projects;
    }

    public void rename(UUID id, String name) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "UPDATE projects SET name = ?, updated_at = ? WHERE id = ?");
            try {
                statement.setString(1, name);
                statement.setLong(2, System.currentTimeMillis());
                statement.setBytes(3, StorageIds.toBytes(id));
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not rename project " + id, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public void delete(UUID id) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "DELETE FROM projects WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not delete project " + id, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private Project readProject(ResultSet result) throws SQLException {
        Project project = new Project();
        project.setId(StorageIds.fromBytes(result.getBytes("id")));
        project.setName(result.getString("name"));
        project.setRootPath(result.getString("root_path"));
        project.setDescription(result.getString("description"));
        project.setMetadataJson(result.getString("metadata_json"));
        project.setCreatedAt(result.getLong("created_at"));
        project.setUpdatedAt(result.getLong("updated_at"));
        return project;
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
