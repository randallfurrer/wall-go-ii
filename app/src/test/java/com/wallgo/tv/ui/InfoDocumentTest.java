package com.wallgo.tv.ui;

import com.wallgo.tv.input.Button;
import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import static org.junit.Assert.*;

public class InfoDocumentTest {
    private byte[] read(String name) throws Exception {
        return Files.readAllBytes(Paths.get("src/main/assets", name + ".tsv"));
    }

    @Test public void portfolioScreensHaveTitlesAndBodyText() throws Exception {
        for (String name : new String[]{"privacy", "project"}) {
            InfoDocument doc = new InfoDocument(new ByteArrayInputStream(read(name)),
                    (line, heading) -> line.length() * 18);
            assertEquals(name.equals("privacy") ? "Privacy and storage" : "Project notes", doc.title);
            assertFalse(doc.paragraphs.isEmpty());
        }
    }

    @Test public void allTextFitsAndAppearsInOrderAcrossPages() throws Exception {
        for (String name : new String[]{"privacy", "project"}) {
            byte[] input = read(name);
            for (int width : new int[]{16, 22, 28}) {
                InfoDocument doc = new InfoDocument(new ByteArrayInputStream(input),
                        (line, heading) -> line.length() * width);
                StringBuilder actual = new StringBuilder(doc.title).append(' ').append(doc.date);
                for (List<InfoDocument.Line> page : doc.pages) {
                    assertFalse(page.isEmpty());
                    int y = -47;
                    for (InfoDocument.Line line : page) {
                        assertTrue(line.offset >= y + 47);
                        assertTrue(line.offset + 47 <= InfoDocument.HEIGHT);
                        assertTrue(line.text.length() * width <= InfoDocument.WIDTH);
                        y = line.offset;
                        actual.append(' ').append(line.text.replace("•  ", ""));
                    }
                    assertFalse(page.get(page.size() - 1).heading);
                }
                String expected = new String(input, StandardCharsets.UTF_8)
                        .replaceAll("(?m)^(h1|h2|p|li)\\t", "").replaceAll("\\r?\\n", " ").trim();
                assertEquals(expected, actual.toString());
            }
        }
    }

    @Test public void singlePageHasNoNextOrPrevious() throws Exception {
        byte[] input = "h1\tTitle\np\tSubtitle\np\tBody\n".getBytes(StandardCharsets.UTF_8);
        InfoDocument doc = new InfoDocument(new ByteArrayInputStream(input),
                (line, heading) -> 18 * line.length());
        assertEquals(1, doc.pages.size());
        assertFalse(doc.navigate(Button.RIGHT));
        assertFalse(doc.navigate(Button.OK));
        assertFalse(doc.navigate(Button.UP));
        assertEquals(0, doc.page);
    }

    @Test public void remotePagesStopAtBothEnds() throws Exception {
        for (String name : new String[]{"privacy", "project"}) {
            InfoDocument doc = new InfoDocument(new ByteArrayInputStream(read(name)),
                    (line, heading) -> 42 * line.length()); // Force multiple pages.
            assertTrue(doc.pages.size() > 1);
            assertEquals(0, doc.page);
            assertFalse(doc.navigate(Button.LEFT));
            assertTrue(doc.navigate(Button.RIGHT));
            assertTrue(doc.navigate(Button.UP));
            assertTrue(doc.navigate(Button.OK));
            while (doc.navigate(Button.DOWN)) assertTrue(doc.page < doc.pages.size());
            assertEquals(doc.pages.size() - 1, doc.page);
            assertFalse(doc.navigate(Button.OK));
            assertFalse(doc.navigate(Button.BACK));
            while (doc.navigate(Button.LEFT)) assertTrue(doc.page >= 0);
            assertEquals(0, doc.page);
        }
    }
}
