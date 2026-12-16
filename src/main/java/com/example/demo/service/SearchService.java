package com.example.demo.service;

import com.example.demo.model.Note;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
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

    @Override
    public void close() {
        search.cancel();
        related.cancel();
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