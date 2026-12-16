package com.example.demo;

import com.example.demo.controller.MainController;
import com.example.demo.model.Note;
import com.example.demo.service.NoteStore;
import com.example.demo.util.UiDialogs;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class CognitiveMapApp extends Application {
    private static final String MAIN_VIEW_FXML = "/com/example/demo/main-view.fxml";
    private static final String STYLESHEET = "/com/example/demo/style.css";

    private Stage primaryStage;
    private NoteStore store;
    private MainController mainController;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        Path dataFile = Path.of(System.getProperty("cogmap.data", "data/notes.json"));

        List<Note> notes;
        try {
            this.store = new NoteStore(dataFile);
            notes = this.store.load();
        } catch (Exception ex) {
            UiDialogs.showError(stage, "Не удалось открыть заметки. Исходный файл не изменён.", errorMessage(ex));
            Platform.exit();
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(resourceUrl(MAIN_VIEW_FXML));
            Parent root = loader.load();
            this.mainController = loader.getController();
            this.mainController.initSession(stage, dataFile, store, notes);

            Scene scene = new Scene(root, 1180, 780);
            URL cssUrl = getClass().getResource(STYLESHEET);
            if (cssUrl != null) {
                scene.getStylesheets().add(cssUrl.toExternalForm());
            }

            stage.setTitle("Когнитивная карта заметок · 0.4");
            stage.setScene(scene);
            stage.setMinWidth(900);
            stage.setMinHeight(600);
            stage.setOnCloseRequest(event -> {
                if (mainController != null && !mainController.saveCurrent()) {
                    event.consume();
                }
            });
            stage.show();
        } catch (IOException ex) {
            UiDialogs.showError(primaryStage, "Не удалось загрузить интерфейс приложения.", errorMessage(ex));
            Platform.exit();
        }
    }

    private URL resourceUrl(String path) throws IOException {
        URL url = getClass().getResource(path);
        if (url == null) {
            throw new IOException("Не найден ресурс: " + path);
        }
        return url;
    }

    private static String errorMessage(Exception ex) {
        return ex.getMessage() == null ? ex.toString() : ex.getMessage();
    }

    @Override
    public void stop() throws Exception {
        if (mainController != null) {
            mainController.shutdown();
        }
        if (store != null) {
            store.close();
        }
    }
}