package com.tetherolide.context;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests file-context identity (path plus content hash) and provenance tracking. */
public class FileContextDeduplicationTest {

    @Test
    public void identityUsesPathAndContentHash() {
        FileContext original = new FileContext("src/Main.java", "class Main {}");
        FileContext same = new FileContext("src/Main.java", "class Main {}");
        FileContext changed = new FileContext("src/Main.java", "class Main { int x; }");
        FileContext elsewhere = new FileContext("src/Other.java", "class Main {}");

        Assertions.assertEquals(original.identity(), same.identity());
        Assertions.assertNotEquals(original.identity(), changed.identity());
        Assertions.assertNotEquals(original.identity(), elsewhere.identity());
    }

    @Test
    public void projectFilesAreDeduplicatedByIdentity() {
        ArrayList<FileContext> files = new ArrayList<FileContext>();
        files.add(new FileContext("src/A.java", "class A {}"));
        files.add(new FileContext("src/A.java", "class A {}"));
        files.add(new FileContext("src/A.java", "class A { int y; }"));
        files.add(new FileContext("src/B.java", "class B {}"));

        ContextRequest request = new ContextRequest();
        request.setMaxContextTokens(2000);
        request.setProjectFiles(files);
        ContextSnapshot snapshot = new ContextBuilder().build(request);

        Assertions.assertEquals(1, snapshot.getDuplicateFileContexts());
        Assertions.assertEquals(3, snapshot.getFileSources().size());
        Assertions.assertEquals("src/A.java", snapshot.getFileSources().get(0));
        Assertions.assertEquals("src/A.java", snapshot.getFileSources().get(1));
        Assertions.assertEquals("src/B.java", snapshot.getFileSources().get(2));
        Assertions.assertTrue(snapshot.getPrefix().contains("class A { int y; }"));
    }

    @Test
    public void retrievedFileBlocksAreDeduplicatedByIdentity() {
        ArrayList<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("class A {}", 0.9, "user", "src/Main.java"));
        retrieved.add(new RetrievedItem("class A {}", 0.8, "user", "src/Main.java"));
        retrieved.add(new RetrievedItem("class B {}", 0.7, "user", "src/Main.java"));
        retrieved.add(new RetrievedItem("class C {}", 0.6, "user", "src/Other.java"));

        ContextRequest request = new ContextRequest();
        request.setMaxContextTokens(2000);
        request.setRetrieved(retrieved);
        ContextSnapshot snapshot = new ContextBuilder().build(request);

        Assertions.assertEquals(1, snapshot.getDuplicateFileContexts());
        Assertions.assertEquals(3, snapshot.getRetrievedCount());
        List<String> sources = snapshot.getFileSources();
        Assertions.assertEquals(3, sources.size());
        Assertions.assertEquals("src/Main.java", sources.get(0));
        Assertions.assertEquals("src/Main.java", sources.get(1));
        Assertions.assertEquals("src/Other.java", sources.get(2));
    }

    @Test
    public void sameTextFromDifferentFilesIsNotAFileDuplicate() {
        ArrayList<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("shared text", 0.9, "user", "src/Main.java"));
        retrieved.add(new RetrievedItem("shared text", 0.8, "assistant", "src/Other.java"));

        ContextRequest request = new ContextRequest();
        request.setMaxContextTokens(2000);
        request.setRetrieved(retrieved);
        ContextSnapshot snapshot = new ContextBuilder().build(request);

        Assertions.assertEquals(0, snapshot.getDuplicateFileContexts());
        Assertions.assertEquals(2, snapshot.getRetrievedCount());
    }
}
