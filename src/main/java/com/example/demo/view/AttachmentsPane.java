package com.example.demo.view;

import com.example.demo.model.Attachment;
import com.example.demo.model.Note;
import com.example.demo.util.UiDialogs;
import java.awt.Desktop;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class AttachmentsPane extends TitledPane {
    private static final int MAX_VISIBLE_HEIGHT = 138;

    private final Window owner;
    private final Path attachmentsFolder;
    private final Predicate<List<Attachment>> saveCallback;
    private final VBox rows = new VBox(4);
    private final ScrollPane scrollPane = new ScrollPane(rows);
    private Note currentNote;

    public AttachmentsPane(Window owner, Path dataFile, Predicate<List<Attachment>> saveCallback) {
        this.owner = owner;
        this.attachmentsFolder = dataFile.toAbsolutePath().resolveSibling("attachments");
        this.saveCallback = saveCallback;

        setId("attachments");
        setAnimated(false);

        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setMinHeight(42);
        setContent(scrollPane);

        managedProperty().bind(visibleProperty());
        showNote(null);
    }

    public void showNote(Note note) {
        this.currentNote = note;
        rows.getChildren().clear();

        int count = note == null ? 0 : note.attachments.size();
        setVisible(count > 0);
        setText("Файлы и ссылки · " + count);
        scrollPane.setPrefHeight(Math.min(MAX_VISIBLE_HEIGHT, count * 46 + 6));

        if (note != null) {
            for (Attachment attachment : note.attachments) {
                rows.getChildren().add(buildRow(attachment));
            }
        }
        scrollPane.setVvalue(0);
    }

    private HBox buildRow(Attachment attachment) {
        boolean isLink = attachment.url() != null;

        Label kindLabel = new Label(isLink ? "Сайт" : "Файл");
        kindLabel.setMinWidth(42);
        kindLabel.getStyleClass().add("subtle");

        Hyperlink link = new Hyperlink(attachment.name());
        link.setMinWidth(40);
        link.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(link, Priority.ALWAYS);
        link.setTooltip(new Tooltip(buildLinkTooltip(attachment, isLink)));
        link.setOnAction(event -> openAttachment(attachment, false));

        Button secondaryAction = new Button(isLink ? "Копировать адрес" : "В папке");
        secondaryAction.setOnAction(event -> handleSecondaryAction(attachment, isLink));

        Button detachButton = new Button("Открепить");
        detachButton.setOnAction(event -> detachAttachment(attachment));

        HBox row = new HBox(8, kindLabel, link, secondaryAction, detachButton);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(3, 6, 3, 6));
        return row;
    }

    private String buildLinkTooltip(Attachment attachment, boolean isLink) {
        if (isLink) {
            return attachment.url();
        }
        return attachment.openDirectly() ? "Открыть копию файла" : "Показать файл в папке";
    }

    private void handleSecondaryAction(Attachment attachment, boolean isLink) {
        if (!isLink) {
            openAttachment(attachment, true);
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(attachment.url());
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void openAttachment(Attachment attachment, boolean showInFolder) {
        try {
            if (attachment.url() != null) {
                Desktop.getDesktop().browse(Attachment.normalizeAddress(attachment.url()));
                return;
            }
            Path filePath = attachment.resolveFile(attachmentsFolder);
            Path target = (showInFolder || !attachment.openDirectly()) ? filePath.getParent() : filePath;
            Desktop.getDesktop().open(target.toFile());
        } catch (Exception ex) {
            UiDialogs.showError(owner, "Не удалось открыть «" + attachment.name() + "»", ex.getMessage());
        }
    }

    private void detachAttachment(Attachment attachment) {
        if (currentNote == null) {
            return;
        }
        String message = attachment.url() == null
                ? "Копия останется в data\\attachments для восстановления из резервной копии. Исходный файл тоже сохранится."
                : "Ссылка исчезнет из этой заметки.";
        boolean confirmed = UiDialogs.confirm(owner, "Открепить «" + attachment.name() + "»?", message);
        if (!confirmed) {
            return;
        }

        List<Attachment> updated = new ArrayList<>(currentNote.attachments);
        updated.remove(attachment);
        if (saveCallback.test(updated)) {
            showNote(currentNote);
        }
    }

    private void appendAttachments(List<Attachment> addedItems) {
        if (currentNote == null || addedItems.isEmpty()) {
            return;
        }
        List<Attachment> updated = new ArrayList<>(currentNote.attachments);
        updated.addAll(addedItems);
        if (saveCallback.test(updated)) {
            showNote(currentNote);
            setExpanded(true);
            scrollPane.setVvalue(1);
        }
    }

    public void addLink() {
        if (currentNote == null) {
            return;
        }

        Dialog<Attachment> dialog = createLinkDialog();
        dialog.showAndWait().ifPresent(attachment -> appendAttachments(List.of(attachment)));
    }

    private Dialog<Attachment> createLinkDialog() {
        Dialog<Attachment> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Добавить ссылку");

        TextField addressField = new TextField();
        addressField.setId("webAddress");
        addressField.setPromptText("https://example.com");
        addressField.setPrefColumnCount(34);

        TextField titleField = new TextField();
        titleField.setId("webTitle");
        titleField.setPromptText("Можно оставить пустым");

        Label previewLabel = new Label("Введите адрес сайта");
        previewLabel.setWrapText(true);
        previewLabel.setMaxWidth(360);

        VBox content = new VBox(6,
                new Label("Адрес сайта"), addressField,
                new Label("Название"), titleField,
                previewLabel
        );

        ButtonType addButtonType = new ButtonType("Добавить", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(addButtonType, ButtonType.CANCEL);

        Node confirmButton = dialog.getDialogPane().lookupButton(addButtonType);
        confirmButton.setDisable(true);

        addressField.textProperty().addListener((obs, oldVal, rawAddress) ->
                updateLinkPreview(rawAddress, previewLabel, confirmButton)
        );

        dialog.setResultConverter(button -> button == addButtonType
                ? Attachment.link(titleField.getText(), addressField.getText())
                : null
        );
        return dialog;
    }

    private void updateLinkPreview(String rawAddress, Label previewLabel, Node confirmButton) {
        try {
            var uri = Attachment.normalizeAddress(rawAddress);
            previewLabel.setText("Откроется сайт " + uri.getHost());
            confirmButton.setDisable(false);
        } catch (IllegalArgumentException ex) {
            previewLabel.setText("Укажите адрес сайта, например example.com или https://example.com/page");
            confirmButton.setDisable(true);
        }
    }

    public void chooseFiles() {
        if (currentNote == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Прикрепить один или несколько файлов");
        List<File> files = chooser.showOpenMultipleDialog(owner);
        if (files != null) {
            addFiles(files);
        }
    }

    public void allowDrop(Region dropTarget) {
        dropTarget.addEventFilter(DragEvent.DRAG_OVER, event -> {
            if (currentNote != null && event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
                event.consume();
            }
        });
        dropTarget.addEventFilter(DragEvent.DRAG_DROPPED, event -> {
            if (currentNote != null && event.getDragboard().hasFiles()) {
                List<File> droppedFiles = List.copyOf(event.getDragboard().getFiles());
                event.setDropCompleted(true);
                event.consume();
                Platform.runLater(() -> addFiles(droppedFiles));
            }
        });
    }

    public void addFiles(List<File> files) {
        if (currentNote == null || files.isEmpty()) {
            return;
        }

        List<String> failures = new ArrayList<>();
        Task<List<Attachment>> copyTask = createCopyTask(files, failures);
        Stage progressStage = createProgressStage(copyTask);

        copyTask.setOnSucceeded(event -> {
            progressStage.hide();
            appendAttachments(copyTask.getValue());
            if (!failures.isEmpty()) {
                UiDialogs.showError(owner, "Часть файлов не удалось прикрепить", String.join("\n", failures));
            }
        });
        copyTask.setOnFailed(event -> {
            progressStage.hide();
            UiDialogs.showError(owner, "Ошибка копирования", copyTask.getException().getMessage());
        });

        progressStage.show();
        new Thread(copyTask, "attachment-copy").start();
    }

    private Task<List<Attachment>> createCopyTask(List<File> files, List<String> failures) {
        return new Task<>() {
            @Override
            protected List<Attachment> call() {
                List<Attachment> copied = new ArrayList<>();
                int index = 0;
                for (File file : files) {
                    updateMessage((++index) + " из " + files.size() + "    " + file.getName());
                    try {
                        copied.add(Attachment.copy(file.toPath(), attachmentsFolder));
                    } catch (Exception ex) {
                        failures.add(file.getName() + " — " + ex.getMessage());
                    }
                }
                return copied;
            }
        };
    }

    private Stage createProgressStage(Task<?> task) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("Копирование файлов");

        Label statusLabel = new Label();
        statusLabel.textProperty().bind(task.messageProperty());

        ProgressBar progressBar = new ProgressBar();
        progressBar.setMaxWidth(Double.MAX_VALUE);

        VBox box = new VBox(12, statusLabel, progressBar);
        box.setPadding(new Insets(18));
        stage.setScene(new Scene(box, 370, 92));
        stage.setOnCloseRequest(event -> event.consume());
        return stage;
    }
}