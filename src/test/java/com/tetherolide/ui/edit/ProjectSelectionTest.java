package com.tetherolide.ui.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.tetherolide.domain.Project;
import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Unit tests for project selection retention and budget validation. */
class ProjectSelectionTest {

    @Test
    void findsTheMatchingProjectById() {
        ArrayList<Project> projects = new ArrayList<Project>();
        Project first = new Project();
        first.setId(UUID.randomUUID());
        Project second = new Project();
        second.setId(UUID.randomUUID());
        projects.add(first);
        projects.add(second);

        assertEquals(1, EditView.indexOfProject(projects, second.getId()));
        assertEquals(-1, EditView.indexOfProject(projects, UUID.randomUUID()));
        assertEquals(-1, EditView.indexOfProject(projects, null));
    }

    @Test
    void budgetFieldsMustBePositiveWholeNumbers() {
        assertNull(EditView.validateBudget("10", "60", "5"));
        assertEquals("Iterations must be a whole number.",
            EditView.validateBudget("x", "60", "5"));
        assertEquals("Timeout must be greater than zero.",
            EditView.validateBudget("10", "0", "5"));
        assertEquals("Max tool calls must be a whole number.",
            EditView.validateBudget("10", "60", "many"));
    }
}
