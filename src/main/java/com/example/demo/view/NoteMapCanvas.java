package com.example.demo.view;

import com.example.demo.model.MapLayout.Edge;
import com.example.demo.model.Note;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import static com.example.demo.model.MapLayout.CARD_HEIGHT;
import static com.example.demo.model.MapLayout.CARD_WIDTH;
import static com.example.demo.model.MapLayout.STEP_X;
import static com.example.demo.model.MapLayout.STEP_Y;

public final class NoteMapCanvas extends Canvas {
    private static final Font TITLE_FONT = Font.font("Segoe UI", FontWeight.BOLD, 14);
    private static final Font DETAIL_FONT = Font.font("Segoe UI", 12);

    private final Map<String, String> labelCache = new HashMap<>();

    private List<Note> notes = List.of();
    private List<Edge> edges = List.of();
    private Set<Note> neighbors = Set.of();
    private Note selected;
    private double scale = 1.0;
    private double offsetX;
    private double offsetY;
    private boolean darkTheme;

    public NoteMapCanvas() {
        setId("mapCanvas");
        setManaged(false);
        setFocusTraversable(true);
    }

    public void setDarkTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
    }

    public void setViewport(double scale, double offsetX, double offsetY) {
        this.scale = scale;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
    }

    public void setGraphData(List<Note> notes, List<Edge> edges, Set<Note> neighbors, Note selected) {
        this.notes = notes;
        this.edges = edges;
        this.neighbors = neighbors;
        this.selected = selected;
        labelCache.clear();
    }

    public double centerX() {
        return getWidth() / 2.0;
    }

    public double centerY() {
        return getHeight() / 2.0;
    }

    public double toWorldX(double screenX) {
        return (screenX - offsetX) / scale;
    }

    public double toWorldY(double screenY) {
        return (screenY - offsetY) / scale;
    }

    public double toScreenX(double worldX) {
        return worldX * scale + offsetX;
    }

    public double toScreenY(double worldY) {
        return worldY * scale + offsetY;
    }

    public void render() {
        GraphicsContext gc = getGraphicsContext2D();
        double width = getWidth();
        double height = getHeight();

        gc.setTransform(1, 0, 0, 1, 0, 0);
        gc.setFill(Color.web(darkTheme ? "#14171d" : "#f8fafc"));
        gc.fillRect(0, 0, width, height);
        gc.setTextAlign(TextAlignment.CENTER);

        if (notes.isEmpty()) {
            gc.setFill(Color.web(darkTheme ? "#9aa4b4" : "#536477"));
            gc.setFont(TITLE_FONT);
            gc.fillText("Дважды нажмите на карту, чтобы создать заметку", centerX(), centerY(), Math.max(1, width - 36));
            return;
        }

        drawGrid(gc, width, height);

        gc.setTransform(scale, 0, 0, scale, offsetX, offsetY);
        drawEdgesPass(gc, width, height, false);
        drawEdgesPass(gc, width, height, true);

        for (Note note : notes) {
            if (note != selected) {
                drawCard(gc, note, width, height);
            }
        }
        if (selected != null) {
            drawCard(gc, selected, width, height);
        }
    }

    private void drawGrid(GraphicsContext gc, double width, double height) {
        double step = 32.0 * scale;
        while (step < 20.0) {
            step *= 2.0;
        }
        gc.setFill(Color.web(darkTheme ? "#282e3b" : "#dce4ec"));
        for (double x = offsetX % step; x < width; x += step) {
            for (double y = offsetY % step; y < height; y += step) {
                gc.fillRect(x, y, 1.4, 1.4);
            }
        }
    }

    private void drawEdgesPass(GraphicsContext gc, double width, double height, boolean activePass) {
        String activeColor = darkTheme ? "#4da3ff" : "#1677ce";
        String normalColor = darkTheme ? "#475266" : "#91a6b9";
        gc.setStroke(Color.web(activePass ? activeColor : normalColor));
        double minWidth = activePass ? 2.0 : 0.8;
        double baseWidth = activePass ? 2.8 : 1.7;
        gc.setLineWidth(Math.max(baseWidth, minWidth / scale));

        double minWorldX = toWorldX(0) - STEP_Y;
        double maxWorldX = toWorldX(width) + STEP_Y;
        double minWorldY = toWorldY(0) - STEP_Y;
        double maxWorldY = toWorldY(height) + STEP_Y;

        for (Edge edge : edges) {
            Note a = edge.a();
            Note b = edge.b();
            boolean isActive = (a == selected || b == selected);
            if (isActive != activePass) {
                continue;
            }
            if (Math.max(a.mapX, b.mapX) < minWorldX || Math.min(a.mapX, b.mapX) > maxWorldX
                    || Math.max(a.mapY, b.mapY) < minWorldY || Math.min(a.mapY, b.mapY) > maxWorldY) {
                continue;
            }
            drawEdgePath(gc, a, b);
        }
    }

    private void drawEdgePath(GraphicsContext gc, Note a, Note b) {
        double dx = Math.abs(a.mapX - b.mapX);
        double dy = Math.abs(a.mapY - b.mapY);

        gc.beginPath();
        gc.moveTo(a.mapX, a.mapY);
        if (dy < CARD_HEIGHT && dx > STEP_X * 1.4) {
            gc.bezierCurveTo(a.mapX, a.mapY - 88, b.mapX, b.mapY - 88, b.mapX, b.mapY);
        } else if (dx < CARD_WIDTH && dy > STEP_Y * 1.4) {
            gc.bezierCurveTo(a.mapX + 155, a.mapY, b.mapX + 155, b.mapY, b.mapX, b.mapY);
        } else {
            gc.lineTo(b.mapX, b.mapY);
        }
        gc.stroke();
    }

    private void drawCard(GraphicsContext gc, Note note, double width, double height) {
        double x = note.mapX;
        double y = note.mapY;
        if (x + CARD_WIDTH / 2.0 < toWorldX(0) || x - CARD_WIDTH / 2.0 > toWorldX(width)
                || y + CARD_HEIGHT / 2.0 < toWorldY(0) || y - CARD_HEIGHT / 2.0 > toWorldY(height)) {
            return;
        }

        boolean isSelected = note == selected;
        boolean isNeighbor = neighbors.contains(note);

        String fillHex;
        if (darkTheme) {
            fillHex = isSelected ? "#1d3557" : "#222731";
        } else {
            fillHex = isSelected ? "#dceeff" : "#ffffff";
        }
        gc.setFill(Color.web(fillHex));
        gc.fillRoundRect(x - CARD_WIDTH / 2.0, y - CARD_HEIGHT / 2.0, CARD_WIDTH, CARD_HEIGHT, 16, 16);

        String strokeHex;
        if (darkTheme) {
            strokeHex = isSelected ? "#58a6ff" : (isNeighbor ? "#3b78b8" : "#3a4252");
        } else {
            strokeHex = isSelected ? "#116bc0" : (isNeighbor ? "#5b9dd5" : "#a8bac9");
        }
        gc.setStroke(Color.web(strokeHex));
        gc.setLineWidth(Math.max(isSelected ? 2.5 : 1.3, 1.0 / scale));
        gc.strokeRoundRect(x - CARD_WIDTH / 2.0, y - CARD_HEIGHT / 2.0, CARD_WIDTH, CARD_HEIGHT, 16, 16);

        if (scale < 0.18) {
            return;
        }

        String rawTitle = note.title.isBlank() ? "Без названия" : note.title;
        String titleText = labelCache.computeIfAbsent(note.id, key -> shorten(rawTitle, TITLE_FONT));
        gc.setFont(TITLE_FONT);
        gc.setFill(Color.web(darkTheme ? "#f0f3f8" : "#172d44"));
        gc.fillText(titleText, x, y - 4);

        String rawTag = note.tags.isEmpty() ? "Без тегов" : "#" + note.tags.get(0);
        String tagText = labelCache.computeIfAbsent("tag:" + note.id, key -> shorten(rawTag, DETAIL_FONT));
        gc.setFont(DETAIL_FONT);
        gc.setFill(Color.web(darkTheme ? "#9aa4b4" : "#526a80"));
        gc.fillText(tagText, x, y + 16);
    }

    private String shorten(String value, Font font) {
        double maxWidth = CARD_WIDTH - 22;
        Text probe = new Text(value);
        probe.setFont(font);
        if (probe.getLayoutBounds().getWidth() <= maxWidth) {
            return value;
        }
        int length = Math.min(60, value.length());
        do {
            probe.setText(value.substring(0, length--) + "…");
        } while (length > 0 && probe.getLayoutBounds().getWidth() > maxWidth);
        return probe.getText();
    }
}