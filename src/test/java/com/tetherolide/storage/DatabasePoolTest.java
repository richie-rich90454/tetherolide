package com.tetherolide.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The bounded connection pool must fail loudly instead of waiting forever. */
public final class DatabasePoolTest {

    @Test
    public void exhaustedPoolTimesOutWithALeakHint() throws Exception {
        Path directory = StorageTestSupport.tempDirectory("tetherolide-pool-");
        Database database = new Database(directory);
        ArrayList<Connection> held = new ArrayList<Connection>();
        String previous = System.getProperty("tetherolide.database.acquireTimeoutSeconds");
        System.setProperty("tetherolide.database.acquireTimeoutSeconds", "1");
        try {
            for (int index = 0; index < 4; index++) {
                held.add(database.connection());
            }
            try {
                database.connection();
                Assertions.fail("the fifth connection must not be granted");
            } catch (SQLException expected) {
                Assertions.assertTrue(expected.getMessage().contains("Timed out"),
                    expected.getMessage());
                Assertions.assertTrue(expected.getMessage().contains("checked out"),
                    expected.getMessage());
            }
        } finally {
            for (int index = 0; index < held.size(); index++) {
                held.get(index).close();
            }
            if (previous == null) {
                System.clearProperty("tetherolide.database.acquireTimeoutSeconds");
            } else {
                System.setProperty("tetherolide.database.acquireTimeoutSeconds", previous);
            }
            database.close();
            StorageTestSupport.deleteTree(directory);
        }
    }
}
