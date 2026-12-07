package com.tetherolide.storage;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Semicolons inside comments or literals must not split a migration statement. */
public final class MigrationStatementSplitTest {

    @Test
    public void semicolonsInsideCommentsAndLiteralsAreIgnored() {
        String sql = "-- first; still a comment\n"
            + "CREATE INDEX idx_a ON t(a);\n"
            + "/* block; comment */\n"
            + "INSERT INTO t(v) VALUES ('a;b');\n"
            + "-- trailing comment\n";
        List<String> statements = MigrationRunner.splitStatements(sql);
        Assertions.assertEquals(2, statements.size(), statements.toString());
        Assertions.assertEquals("CREATE INDEX idx_a ON t(a)", statements.get(0));
        Assertions.assertEquals("INSERT INTO t(v) VALUES ('a;b')", statements.get(1));
    }

    @Test
    public void doubledQuotesStayInsideTheLiteral() {
        List<String> statements = MigrationRunner.splitStatements(
            "INSERT INTO t(v) VALUES ('it''s; fine');");
        Assertions.assertEquals(1, statements.size());
        Assertions.assertEquals("INSERT INTO t(v) VALUES ('it''s; fine')", statements.get(0));
    }

    @Test
    public void emptyAndCommentOnlyScriptsProduceNoStatements() {
        Assertions.assertTrue(MigrationRunner.splitStatements("").isEmpty());
        Assertions.assertTrue(MigrationRunner.splitStatements("-- only a comment;\n").isEmpty());
        Assertions.assertTrue(MigrationRunner.splitStatements("/* only; */").isEmpty());
    }
}
