package com.example.demo.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Координаты узлов на карте и расчёт связей между заметками. */
public final class MapLayout {
    public static final double CARD_WIDTH = 186;
    public static final double CARD_HEIGHT = 64;
    public static final double STEP_X = 246;
    public static final double STEP_Y = 115;

    public record Edge(Note a, Note b) {
    }

    private MapLayout() {
    }

    public static boolean isPlaced(Note note) {
        return note.mapX != null && note.mapY != null
                && Double.isFinite(note.mapX) && Double.isFinite(note.mapY);
    }

    public static List<Edge> edges(List<Note> notes) {
        Map<String, Note> byId = new HashMap<>();
        for (Note note : notes) {
            byId.put(note.id, note);
        }

        Set<Edge> unique = new LinkedHashSet<>();
        for (Note note : notes) {
            for (String targetId : note.links) {
                Note other = byId.get(targetId);
                if (other != null && note != other) {
                    Edge edge = targetId.compareTo(note.id) < 0
                            ? new Edge(other, note)
                            : new Edge(note, other);
                    unique.add(edge);
                }
            }
        }
        return new ArrayList<>(unique);
    }

    /** Размещает связанные заметки ближе друг к другу на сетке. */
    public static void arrange(List<Note> notes) {
        if (notes.isEmpty()) {
            return;
        }

        Map<Note, List<Note>> neighbors = buildNeighbors(notes);
        List<Note> roots = new ArrayList<>(notes);
        roots.sort(Comparator.comparingInt((Note n) -> neighbors.get(n).size()).reversed());

        int cols = Math.max(1, (int) Math.ceil(Math.sqrt(notes.size() * 0.8)));
        int rows = (notes.size() + cols - 1) / cols;

        List<Integer> freeCells = new ArrayList<>(rows * cols);
        for (int i = 0; i < rows * cols; i++) {
            freeCells.add(i);
        }

        Set<Note> placed = new HashSet<>();
        Set<Note> visited = new HashSet<>();
        ArrayDeque<Note> queue = new ArrayDeque<>();

        for (Note root : roots) {
            if (!visited.add(root)) {
                continue;
            }
            queue.add(root);
            while (!queue.isEmpty()) {
                Note current = queue.remove();
                int cellIndex = pickClosestCell(current, neighbors.get(current), placed, freeCells, cols, rows);
                int cell = freeCells.remove(cellIndex);

                current.mapX = (cell % cols) * STEP_X + ((cell / cols) % 2) * 28.0;
                current.mapY = (cell / cols) * STEP_Y;
                placed.add(current);

                for (Note neighbor : neighbors.get(current)) {
                    if (visited.add(neighbor)) {
                        queue.add(neighbor);
                    }
                }
            }
        }
    }

    private static Map<Note, List<Note>> buildNeighbors(List<Note> notes) {
        Map<Note, List<Note>> neighbors = new LinkedHashMap<>();
        for (Note note : notes) {
            neighbors.put(note, new ArrayList<>());
        }
        for (Edge edge : edges(notes)) {
            neighbors.get(edge.a).add(edge.b);
            neighbors.get(edge.b).add(edge.a);
        }
        return neighbors;
    }

    private static int pickClosestCell(
            Note note,
            List<Note> nodeNeighbors,
            Set<Note> placed,
            List<Integer> freeCells,
            int cols,
            int rows
    ) {
        double targetX = 0;
        double targetY = 0;
        int placedCount = 0;

        for (Note other : nodeNeighbors) {
            if (placed.contains(other)) {
                targetX += other.mapX;
                targetY += other.mapY;
                placedCount++;
            }
        }

        if (placedCount > 0) {
            targetX /= placedCount;
            targetY /= placedCount;
        } else {
            targetX = (cols - 1) * STEP_X / 2.0;
            targetY = (rows - 1) * STEP_Y / 2.0;
        }

        if (nodeNeighbors.isEmpty()) {
            return 0;
        }

        int bestIndex = 0;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < freeCells.size(); i++) {
            int cell = freeCells.get(i);
            double dx = (cell % cols) * STEP_X - targetX;
            double dy = (cell / cols) * STEP_Y - targetY;
            double dist = dx * dx + dy * dy;
            if (dist < bestDistance) {
                bestDistance = dist;
                bestIndex = i;
            }
        }
        return bestIndex;
    }

    /** Ищет ближайшее свободное место по расширяющимся квадратам. */
    public static void placeNear(Note note, List<Note> notes, double x, double y) {
        for (int radius = 0; ; radius++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) {
                        continue;
                    }
                    double candidateX = x + dx * STEP_X;
                    double candidateY = y + dy * STEP_Y;
                    if (!overlapsAny(note, notes, candidateX, candidateY)) {
                        note.mapX = candidateX;
                        note.mapY = candidateY;
                        return;
                    }
                }
            }
        }
    }

    private static boolean overlapsAny(Note current, List<Note> notes, double x, double y) {
        for (Note other : notes) {
            if (other != current && isPlaced(other)
                    && Math.abs(x - other.mapX) < CARD_WIDTH + 16
                    && Math.abs(y - other.mapY) < CARD_HEIGHT + 16) {
                return true;
            }
        }
        return false;
    }
}