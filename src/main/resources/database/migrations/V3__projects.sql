ALTER TABLE projects ADD description CLOB;

CREATE INDEX idx_project_updated ON projects(updated_at, id);
