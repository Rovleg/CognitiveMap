package com.example.demo.service;

import com.example.demo.model.Note;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javafx.application.Platform;

/** Фоновый воркер для поиска и подбора похожих заметок с версионированием запросов. */
public final class SearchService implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "MiniLM");
        thread.setDaemon(true);
        return thread;
    });

    private NeuralSearch model;
    public final Request search = new Request();
    public final Request related = new Request();
    public final Request autoLink = new Request();

    public record LinkSuggestion(String sourceId, String targetId, double score) {
    }

    public final class Request {
        private final AtomicInteger version = new AtomicInteger();

        public void cancel() {
            version.incrementAndGet();
        }

        public void run(
                String query,
                List<Note> notes,
                Consumer<String> progress,
                Consumer<List<NeuralSearch.Match>> done,
                Consumer<String> error
        ) {
            int requestId = version.incrementAndGet();
            List<NeuralSearch.Document> docs = notes.stream()
                    .map(note -> new NeuralSearch.Document(note.id, note.text()))
                    .toList();

            worker.execute(() -> executeRequest(requestId, query, docs, progress, done, error));
        }

        private void executeRequest(
                int requestId,
                String query,
                List<NeuralSearch.Document> docs,
                Consumer<String> progress,
                Consumer<List<NeuralSearch.Match>> done,
                Consumer<String> error
        ) {
            if (version.get() != requestId) {
                return;
            }
            try {
                if (model == null) {
                    model = new NeuralSearch(Path.of("models"));
                }
                List<NeuralSearch.Match> matches = model.search(
                        query,
                        docs,
                        statusText -> notifyProgress(requestId, progress, statusText),
                        () -> version.get() != requestId
                );
                Platform.runLater(() -> {
                    if (version.get() == requestId) {
                        done.accept(matches);
                    }
                });
            } catch (Exception | LinkageError ex) {
                Platform.runLater(() -> {
                    if (version.get() == requestId) {
                        error.accept("MiniLM недоступна. Проверьте папки models и lib. " + ex.getMessage());
                    }
                });
            }
        }

        private void notifyProgress(int requestId, Consumer<String> progress, String statusText) {
            if (progress == null) {
                return;
            }
            Platform.runLater(() -> {
                if (version.get() == requestId) {
                    progress.accept(statusText);
                }
            });
        }
    }

    public void suggestAutoLinks(
            List<Note> notes,
            double threshold,
            Consumer<String> progress,
            Consumer<List<LinkSuggestion>> done,
            Consumer<String> error
    ) {
        int requestId = autoLink.version.incrementAndGet();
        List<NeuralSearch.Document> docs = notes.stream()
                .map(note -> new NeuralSearch.Document(note.id, note.text()))
                .toList();

        Map<String, Set<String>> existingLinks = new HashMap<>();
        for (Note note : notes) {
            Set<String> set = existingLinks.computeIfAbsent(note.id, k -> new HashSet<>());
            if (note.links != null) {
                for (String targetId : note.links) {
                    set.add(targetId);
                    existingLinks.computeIfAbsent(targetId, k -> new HashSet<>()).add(note.id);
                }
            }
        }

        worker.execute(() -> executeAutoLinkBatch(requestId, docs, existingLinks, threshold, progress, done, error));
    }

    private void executeAutoLinkBatch(
            int requestId,
            List<NeuralSearch.Document> docs,
            Map<String, Set<String>> existingLinks,
            double threshold,
            Consumer<String> progress,
            Consumer<List<LinkSuggestion>> done,
            Consumer<String> error
    ) {
        if (autoLink.version.get() != requestId) {
            return;
        }
        try {
            if (model == null) {
                model = new NeuralSearch(Path.of("models"));
            }

            List<LinkSuggestion> suggestions = new ArrayList<>();
            Set<String> plannedPairs = new HashSet<>();

            for (int i = 0; i < docs.size(); i++) {
                if (autoLink.version.get() != requestId) {
                    return;
                }
                NeuralSearch.Document source = docs.get(i);
                if (source.text().isBlank()) {
                    continue;
                }

                final int step = i + 1;
                final int total = docs.size();
                notifyAutoLinkProgress(requestId, progress, "Анализ связей: " + step + " / " + total);

                List<NeuralSearch.Match> matches = model.search(
                        source.text(),
                        docs,
                        null,
                        () -> autoLink.version.get() != requestId
                );

                for (NeuralSearch.Match match : matches) {
                    if (match.score() < threshold) {
                        break;
                    }
                    String targetId = match.id();
                    if (targetId.equals(source.id())) {
                        continue;
                    }
                    if (existingLinks.getOrDefault(source.id(), Set.of()).contains(targetId)) {
                        continue;
                    }
                    String pairKey = source.id().compareTo(targetId) < 0
                            ? source.id() + "|" + targetId
                            : targetId + "|" + source.id();
                    if (plannedPairs.add(pairKey)) {
                        suggestions.add(new LinkSuggestion(source.id(), targetId, match.score()));
                    }
                }
            }

            Platform.runLater(() -> {
                if (autoLink.version.get() == requestId) {
                    done.accept(suggestions);
                }
            });
        } catch (Exception | LinkageError ex) {
            Platform.runLater(() -> {
                if (autoLink.version.get() == requestId) {
                    error.accept("MiniLM недоступна. Проверьте папки models и lib. " + ex.getMessage());
                }
            });
        }
    }

    private void notifyAutoLinkProgress(int requestId, Consumer<String> progress, String statusText) {
        if (progress == null) {
            return;
        }
        Platform.runLater(() -> {
            if (autoLink.version.get() == requestId) {
                progress.accept(statusText);
            }
        });
    }

    @Override
    public void close() {
        search.cancel();
        related.cancel();
        autoLink.cancel();
        worker.execute(() -> {
            try {
                if (model != null) {
                    model.close();
                }
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        });
        worker.shutdown();
    }


}