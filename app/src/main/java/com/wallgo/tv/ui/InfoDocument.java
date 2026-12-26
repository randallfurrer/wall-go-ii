package com.wallgo.tv.ui;

import com.wallgo.tv.input.Button;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Offline notes. Each UTF-8 row contains a tag, a tab and the text to show. */
final class InfoDocument {
    static final int WIDTH = 1510;
    static final int BODY = 35;
    static final int HEAD = 38;
    static final int HEIGHT = 675;
    interface Measure { float width(String text, boolean heading); }

    static final class Line {
        final String text;
        final boolean heading;
        final int offset;

        Line(String text, boolean heading, int offset) {
            this.text = text;
            this.heading = heading;
            this.offset = offset;
        }
    }

    final String title, date;
    final List<Line> paragraphs = new ArrayList<>();
    final List<List<Line>> pages = new ArrayList<>();
    int page;

    InfoDocument(InputStream input, Measure measure) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            title = reader.readLine().split("\t", 2)[1];
            date = reader.readLine().split("\t", 2)[1];
            List<Line> section = new ArrayList<>();
            String row;
            while ((row = reader.readLine()) != null) {
                String[] fields = row.split("\t", 2);
                boolean heading = fields[0].equals("h2");
                if (heading) {
                    appendSection(section);
                    section.clear();
                }
                String text = fields[0].equals("li") ? "•  " + fields[1] : fields[1];
                paragraphs.add(new Line(text, heading, 0));
                int gap = heading ? 22 : 12;
                int start = 0;
                while (start < text.length()) {
                    int end = text.length();
                    while (measure.width(text.substring(start, end), heading) > WIDTH) {
                        int space = text.lastIndexOf(' ', end - 1);
                        if (space <= start) break; // GameView fits an unusually long single word.
                        end = space;
                    }
                    section.add(new Line(text.substring(start, end), heading, gap));
                    gap = 0;
                    start = end + 1;
                }
            }
            appendSection(section);
        }
    }

    // Keep each heading with its paragraphs when the whole section fits on a page.
    private int used;
    private void appendSection(List<Line> section) {
        int height = 0;
        for (Line line : section) height += 47 + line.offset;
        if (used + height > HEIGHT) used = 0;
        for (Line line : section) {
            if (used + 47 + line.offset > HEIGHT) used = 0;
            if (used == 0) pages.add(new ArrayList<>());
            used += line.offset;
            pages.get(pages.size() - 1).add(new Line(line.text, line.heading, used));
            used += 47;
        }
    }

    boolean navigate(Button button) {
        int previous = page;
        if (button == Button.UP || button == Button.LEFT) page = Math.max(0, page - 1);
        if (button == Button.DOWN || button == Button.RIGHT || button == Button.OK)
            page = Math.min(pages.size() - 1, page + 1);
        return previous != page;
    }
}
