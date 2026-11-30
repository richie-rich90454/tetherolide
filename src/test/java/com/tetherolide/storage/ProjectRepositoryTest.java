package com.tetherolide.storage;

import com.tetherolide.domain.Project;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies project save, find, rename, delete, and paginated listing. */
public final class ProjectRepositoryTest {

    private Path directory;
    private Database database;
    private ProjectRepository projects;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-project-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.projects = new ProjectRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void projectRoundTripPersistsEveryField() {
        Project project = new Project();
        project.setName("Alpha");
        project.setRootPath("/work/alpha");
        project.setDescription("First project");
        project.setMetadataJson("{\"key\":1}");
        project.setCreatedAt(100L);
        project.setUpdatedAt(200L);
        this.projects.save(project);

        Project loaded = this.projects.find(project.getId());
        Assertions.assertNotNull(loaded);
        Assertions.assertEquals(project.getId(), loaded.getId());
        Assertions.assertEquals("Alpha", loaded.getName());
        Assertions.assertEquals("/work/alpha", loaded.getRootPath());
        Assertions.assertEquals("First project", loaded.getDescription());
        Assertions.assertEquals("{\"key\":1}", loaded.getMetadataJson());
        Assertions.assertEquals(100L, loaded.getCreatedAt());
        Assertions.assertEquals(200L, loaded.getUpdatedAt());

        loaded.setName("Alpha two");
        loaded.setRootPath("/work/alpha-two");
        this.projects.save(loaded);
        Project updated = this.projects.find(project.getId());
        Assertions.assertEquals("Alpha two", updated.getName());
        Assertions.assertEquals("/work/alpha-two", updated.getRootPath());
    }

    @Test
    public void renameChangesNameAndUpdatedAt() {
        Project project = this.project("Before", 10L);
        this.projects.save(project);

        this.projects.rename(project.getId(), "After");

        Project renamed = this.projects.find(project.getId());
        Assertions.assertEquals("After", renamed.getName());
        Assertions.assertTrue(renamed.getUpdatedAt() > 10L);
    }

    @Test
    public void listPaginatesNewestFirst() {
        this.projects.save(this.project("First", 100L));
        this.projects.save(this.project("Second", 200L));
        this.projects.save(this.project("Third", 300L));

        List<Project> pageOne = this.projects.list(2, 0);
        Assertions.assertEquals(2, pageOne.size());
        Assertions.assertEquals("Third", pageOne.get(0).getName());
        Assertions.assertEquals("Second", pageOne.get(1).getName());

        List<Project> pageTwo = this.projects.list(2, 2);
        Assertions.assertEquals(1, pageTwo.size());
        Assertions.assertEquals("First", pageTwo.get(0).getName());
        Assertions.assertEquals(0, this.projects.list(0, 0).size());
    }

    @Test
    public void deleteRemovesProject() {
        Project project = this.project("Temporary", 100L);
        this.projects.save(project);

        this.projects.delete(project.getId());

        Assertions.assertNull(this.projects.find(project.getId()));
        Assertions.assertEquals(0, this.projects.list(10, 0).size());
    }

    private Project project(String name, long updatedAt) {
        Project project = new Project();
        project.setName(name);
        project.setRootPath("/work/" + name);
        project.setUpdatedAt(updatedAt);
        project.setCreatedAt(updatedAt);
        return project;
    }
}
