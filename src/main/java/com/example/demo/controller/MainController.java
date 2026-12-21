package com.example.demo.controller;

import com.example.demo.model.Attachment;
import com.example.demo.model.MapLayout;
import com.example.demo.model.Note;
import com.example.demo.service.NoteStore;
import com.example.demo.service.SearchService;
import com.example.demo.service.Tags;
import com.example.demo.util.UiDialogs;
import com.example.demo.view.AttachmentsPane;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.animation.PauseTransition;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.Duration;
import java.util.prefs.Preferences;

public final class MainController {
    private static final int MAX_NOTES = 2000;
    private static final double MIN_SIMILARITY_SCORE = 0.20;
    private static final double AUTO_LINK_SCORE = 0.40;
    private static final String PREF_DARK_THEME = "dark_theme";
    private final Preferences prefs = Preferences.userNodeForPackage(MainController.class);

    @FXML
    private TextField searchField;
    @FXML
    private Label counterLabel;
    @FXML
    private ListView<Note> notesListView;
    @FXML
    private TabPane mainTabPane;
    @FXML
    private Tab mapTab;
    @FXML
    private MapTabController mapTabContentController;
    @FXML
    private VBox editorPane;
    @FXML
    private TextField titleField;
    @FXML
    private Label metaLabel;
    @FXML
    private TextField tagsField;
    @FXML
    private TextArea contentArea;
    @FXML
    private FlowPane editorActionsPane;
    @FXML
    private Button attachFileButton;
    @FXML
    private Button attachLinkButton;
    @FXML
    private VBox attachmentsHost;
    @FXML
    private TitledPane relationsPane;
    @FXML
    private VBox relationsListBox;
    @FXML
    private Label statusLabel;
    @FXML
    private BorderPane rootPane;
    @FXML
    private Button themeToggleButton;
    @FXML
    private Button linkNotesButton;

    private boolean autoLinkingInProgress;

    private final SearchService searchService = new SearchService();
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(280));
    private final PauseTransition autoSaveDebounce = new PauseTransition(Duration.millis(300));
    private final Map<String, Double> matchScores = new HashMap<>();

    private Window ownerWindow;
    private Path dataFile;
    private NoteStore store;
    private List<Note> notes = new ArrayList<>();
    private Note selectedNote;
    private AttachmentsPane attachmentsPane;
    private boolean suppressEvents;
    private boolean dirty;
    private boolean darkTheme;

    @FXML
    private void initialize() {
        setupListView();
        setupBindingsAndListeners();
        if (mapTabContentController != null) {
            mapTabContentController.configure(
                    this::selectFromMap,
                    this::openNoteInEditor,
                    this::toggleLink,
                    this::createNoteOnMap,
                    this::persistNotes
            );
        }
    }

    public void initSession(Window ownerWindow, Path dataFile, NoteStore store, List<Note> initialNotes) {
        boolean savedDarkTheme = prefs.getBoolean(PREF_DARK_THEME, false);
        applyTheme(savedDarkTheme);

        this.ownerWindow = ownerWindow;
        this.dataFile = dataFile;
        this.store = store;
        this.notes = new ArrayList<>(initialNotes);

        this.attachmentsPane = new AttachmentsPane(ownerWindow, dataFile, this::saveAttachments);
        this.attachmentsPane.allowDrop(editorPane);
        attachmentsHost.getChildren().setAll(attachmentsPane);

        refreshList();
        if (!notes.isEmpty()) {
            notesListView.getSelectionModel().selectFirst();
        } else {
            selectNote(null);
        }
        statusLabel.setText("Данные: " + dataFile.toAbsolutePath());
    }

    private void setupListView() {
        notesListView.setId("notes");
        notesListView.setPlaceholder(styledLabel("Заметок не найдено", "subtle"));
        notesListView.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(Note note, boolean empty) {
                super.updateItem(note, empty);
                if (empty || note == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                setGraphic(buildNoteCellContent(note));
                setText(null);
            }
        });
        notesListView.setOnMouseClicked(event -> {
            Note clicked = notesListView.getSelectionModel().getSelectedItem();
            if (isOnMapTab() && clicked != null && mapTabContentController != null) {
                mapTabContentController.reveal(clicked);
            }
        });
    }

    private VBox buildNoteCellContent(Note note) {
        String titleText = note.title.isBlank() ? "Новая заметка" : note.title;
        Label titleLbl = styledLabel(titleText, "note-title");
        titleLbl.setWrapText(true);
        titleLbl.setMaxWidth(230);

        String tagsText = note.tags.isEmpty() ? "Без тегов" : String.join(" · ", note.tags);
        Label detailLbl = styledLabel(tagsText, "subtle");
        detailLbl.setMaxWidth(230);

        VBox box = new VBox(5, titleLbl, detailLbl);
        box.setPadding(new Insets(7, 3, 7, 3));
        if (matchScores.containsKey(note.id)) {
            double score = matchScores.getOrDefault(note.id, 0.0);
            box.getChildren().add(styledLabel(String.format(java.util.Locale.ROOT, "Сходство: %.2f", score), "score"));
        }
        return box;
    }

    private void setupBindingsAndListeners() {
        searchField.setId("search");
        titleField.setId("title");
        tagsField.setId("tags");
        contentArea.setId("content");
        attachFileButton.setId("attachFile");
        attachLinkButton.setId("attachLink");

        editorActionsPane.disableProperty().bind(contentArea.disableProperty());

        searchDebounce.setOnFinished(event -> runSemanticSearch());
        searchField.textProperty().addListener((obs, oldVal, newVal) -> refreshList());

        autoSaveDebounce.setOnFinished(event -> saveCurrent());
        titleField.textProperty().addListener((obs, oldVal, newVal) -> markDirtyAndScheduleSave());
        tagsField.textProperty().addListener((obs, oldVal, newVal) -> markDirtyAndScheduleSave());
        contentArea.textProperty().addListener((obs, oldVal, newVal) -> markDirtyAndScheduleSave());

        notesListView.getSelectionModel().selectedItemProperty().addListener((obs, oldNote, newNote) -> {
            if (suppressEvents || newNote == null) {
                return;
            }
            if (!saveCurrent()) {
                syncSelectionWithList();
                return;
            }
            selectNote(newNote);
            if (isOnMapTab() && mapTabContentController != null) {
                mapTabContentController.endLinkingMode();
                mapTabContentController.reveal(newNote);
            }
        });

        mainTabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            saveCurrent();
            if (mapTabContentController != null) {
                mapTabContentController.endLinkingMode();
                renderMapIfActive();
                if (isOnMapTab()) {
                    mapTabContentController.showIfOutside(selectedNote);
                }
            }
            refreshRelations();
        });

        relationsPane.expandedProperty().addListener((obs, oldVal, expanded) -> refreshRelations());
    }

    @FXML
    private void onNewNote() {
        if (!saveCurrent()) {
            return;
        }
        if (isOnMapTab() && mapTabContentController != null) {
            mapTabContentController.createNoteAtCenter();
            return;
        }
        Note created = new Note();
        created.title = "Новая заметка " + (notes.size() + 1);
        if (addNote(created)) {
            titleField.requestFocus();
            titleField.selectAll();
        }
    }

    @FXML
    private void onDeleteNote() {
        if (selectedNote == null || !saveCurrent()) {
            return;
        }
        boolean confirmed = UiDialogs.confirm(
                ownerWindow,
                "Удаление заметки",
                "Удалить заметку «" + selectedNote.title + "» и её связи?"
        );
        if (!confirmed) {
            return;
        }

        List<Note> snapshotNotes = new ArrayList<>(notes);
        Map<String, List<String>> snapshotLinks = new HashMap<>();
        notes.forEach(n -> snapshotLinks.put(n.id, new ArrayList<>(n.links)));

        String targetId = selectedNote.id;
        notes.remove(selectedNote);
        notes.forEach(n -> n.links.remove(targetId));

        if (!persistNotes()) {
            notes = snapshotNotes;
            notes.forEach(n -> n.links = snapshotLinks.get(n.id));
            return;
        }

        searchField.clear();
        selectNote(notes.isEmpty() ? null : notes.get(0));
        refreshList();
        statusLabel.setText("Заметка удалена");
    }

    @FXML
    private void onLinkNotes() {
        if (!saveCurrent()) {
            return;
        }
        if (autoLinkingInProgress) {
            return;
        }
        if (notes.size() < 2) {
            statusLabel.setText("Недостаточно заметок для автосвязывания");
            openMapTab();
            return;
        }

        autoLinkingInProgress = true;
        setLinkNotesBusy(true);
        statusLabel.setText("Запускаю автосвязывание…");

        Map<String, Note> byId = new HashMap<>();
        for (Note note : notes) {
            byId.put(note.id, note);
        }

        List<Note> snapshotNotes = new ArrayList<>(notes);
        Map<String, List<String>> snapshotLinks = new HashMap<>();
        for (Note note : notes) {
            snapshotLinks.put(note.id, new ArrayList<>(note.links));
        }

        searchService.suggestAutoLinks(
                notes,
                AUTO_LINK_SCORE,
                statusLabel::setText,
                suggestions -> {
                    int added = 0;
                    for (var suggestion : suggestions) {
                        Note source = byId.get(suggestion.sourceId());
                        Note target = byId.get(suggestion.targetId());
                        if (source == null || target == null || source == target) {
                            continue;
                        }
                        // Существующие связи (ручные и прошлые автосвязи) не трогаем
                        if (areConnected(source, target)) {
                            continue;
                        }
                        if (!source.links.contains(target.id)) {
                            source.links.add(target.id);
                            added++;
                        }
                    }

                    if (added > 0) {
                        if (!persistNotes()) {
                            notes = snapshotNotes;
                            for (Note note : notes) {
                                List<String> prev = snapshotLinks.get(note.id);
                                if (prev != null) {
                                    note.links = prev;
                                }
                            }
                            finishAutoLink("Не удалось сохранить новые связи", false);
                            return;
                        }
                        finishAutoLink("Добавлено новых связей: " + added, true);
                    } else {
                        finishAutoLink("Новых сильных связей не найдено", false);
                    }
                },
                errorMessage -> finishAutoLink(errorMessage, false)
        );
    }

    @FXML
    private void onSuggestTags() {
        if (selectedNote == null) {
            return;
        }
        List<String> keywords = Tags.keywords(titleField.getText() + " " + contentArea.getText());
        tagsField.setText(String.join(", ", keywords));
        saveCurrent();
    }

    @FXML
    private void onAttachFile() {
        if (attachmentsPane != null) {
            attachmentsPane.chooseFiles();
        }
    }

    @FXML
    private void onAttachLink() {
        if (attachmentsPane != null) {
            attachmentsPane.addLink();
        }
    }

    @FXML
    private void onToggleTheme() {
        boolean nextDark = !darkTheme;
        prefs.putBoolean(PREF_DARK_THEME, nextDark);
        applyTheme(nextDark);
    }

    private void createNoteOnMap(double worldX, double worldY) {
        UiDialogs.promptText(
                ownerWindow,
                "Новая заметка",
                "Добавить заметку на карту",
                "Название",
                "Новая заметка " + (notes.size() + 1)
        ).ifPresent(name -> {
            Note note = new Note();
            note.title = name;
            MapLayout.placeNear(note, notes, worldX, worldY);
            if (mapTabContentController != null) {
                mapTabContentController.endLinkingMode();
            }
            if (addNote(note) && mapTabContentController != null) {
                mapTabContentController.showIfOutside(note);
            }
        });
    }

    private boolean addNote(Note note) {
        if (notes.size() >= MAX_NOTES) {
            statusLabel.setText("Лимит — " + MAX_NOTES + " заметок");
            return false;
        }
        notes.add(0, note);
        if (!persistNotes()) {
            notes.remove(note);
            return false;
        }
        searchField.clear();
        selectNote(note);
        refreshList();
        notesListView.scrollTo(note);
        return true;
    }

    private void markDirtyAndScheduleSave() {
        if (!suppressEvents && selectedNote != null) {
            dirty = true;
            autoSaveDebounce.playFromStart();
        }
    }

    private void refreshList() {
        searchDebounce.stop();
        searchService.search.cancel();
        if (searchField.getText().isBlank()) {
            matchScores.clear();
            showNotesInList(notes);
            counterLabel.setText("Все заметки · " + notes.size());
        } else {
            counterLabel.setText("Ищу по смыслу…");
            searchDebounce.playFromStart();
        }
    }

    private void runSemanticSearch() {
        if (dirty && !saveCurrent()) {
            return;
        }
        searchDebounce.stop();
        String query = searchField.getText().trim();
        if (query.isBlank()) {
            return;
        }

        Map<String, Note> byId = new HashMap<>();
        notes.forEach(n -> byId.put(n.id, n));

        searchService.search.run(
                query,
                notes,
                counterLabel::setText,
                matches -> {
                    matchScores.clear();
                    List<Note> found = new ArrayList<>();
                    for (var hit : matches) {
                        if (hit.score() < MIN_SIMILARITY_SCORE) {
                            break;
                        }
                        matchScores.put(hit.id(), hit.score());
                        Note matchedNote = byId.get(hit.id());
                        if (matchedNote != null) {
                            found.add(matchedNote);
                        }
                    }
                    showNotesInList(found);
                    counterLabel.setText("Найдено " + found.size() + " из " + notes.size());
                },
                errorMessage -> {
                    matchScores.clear();
                    showNotesInList(List.of());
                    counterLabel.setText("Ошибка нейропоиска");
                    statusLabel.setText(errorMessage);
                }
        );
    }

    private void showNotesInList(List<Note> items) {
        suppressEvents = true;
        notesListView.getItems().setAll(items);
        syncSelectionWithList();
    }

    private void syncSelectionWithList() {
        suppressEvents = true;
        if (selectedNote != null && notesListView.getItems().contains(selectedNote)) {
            notesListView.getSelectionModel().select(selectedNote);
        } else {
            notesListView.getSelectionModel().clearSelection();
        }
        suppressEvents = false;
    }

    private void selectNote(Note note) {
        suppressEvents = true;
        this.selectedNote = note;
        if (attachmentsPane != null) {
            attachmentsPane.showNote(note);
        }
        this.dirty = false;

        titleField.setText(note == null ? "" : note.title);
        contentArea.setText(note == null ? "" : note.content);
        tagsField.setText(note == null ? "" : String.join(", ", note.tags));

        boolean disabled = note == null;
        titleField.setDisable(disabled);
        contentArea.setDisable(disabled);
        tagsField.setDisable(disabled);

        metaLabel.setText(note == null ? "Создайте заметку" : "Изменено: " + UiDialogs.formatShortDateTime(note.updatedAt));
        suppressEvents = false;

        refreshRelations();
        renderMapIfActive();
    }

    public boolean saveCurrent() {
        if (selectedNote == null || suppressEvents || !dirty) {
            return true;
        }
        autoSaveDebounce.stop();

        selectedNote.title = titleField.getText().trim();
        selectedNote.content = contentArea.getText();
        selectedNote.tags = parseTags(tagsField.getText());
        selectedNote.updatedAt = LocalDateTime.now().toString();

        if (!persistNotes()) {
            return false;
        }

        metaLabel.setText("Изменено: " + UiDialogs.formatShortDateTime(selectedNote.updatedAt));
        String displayTitle = selectedNote.title.isBlank() ? "Новая заметка" : selectedNote.title;
        statusLabel.setText("Открыта заметка: " + displayTitle);
        dirty = false;
        notesListView.refresh();
        if (!searchField.getText().isBlank()) {
            refreshList();
        }
        refreshRelations();
        return true;
    }



    private static List<String> parseTags(String rawTags) {
        return new ArrayList<>(Arrays.stream(rawTags.split(","))
                .map(String::trim)
                .filter(tag -> !tag.isBlank())
                .distinct()
                .toList());
    }

    private boolean saveAttachments(List<Attachment> nextAttachments) {
        if (selectedNote == null || !saveCurrent()) {
            return false;
        }
        List<Attachment> previous = selectedNote.attachments;
        String previousUpdatedAt = selectedNote.updatedAt;

        selectedNote.attachments = nextAttachments;
        selectedNote.updatedAt = LocalDateTime.now().toString();

        if (!persistNotes()) {
            selectedNote.attachments = previous;
            selectedNote.updatedAt = previousUpdatedAt;
            return false;
        }
        metaLabel.setText("Изменено: " + UiDialogs.formatShortDateTime(selectedNote.updatedAt));
        statusLabel.setText("Файлы и ссылки сохранены");
        return true;
    }

    private boolean persistNotes() {
        try {
            store.save(notes);
            return true;
        } catch (Exception ex) {
            UiDialogs.showError(ownerWindow, "Не удалось сохранить изменения", messageOf(ex));
            return false;
        }
    }

    private boolean areConnected(Note first, Note second) {
        return first.links.contains(second.id) || second.links.contains(first.id);
    }

    private void toggleLink(Note other) {
        if (selectedNote == null || selectedNote == other || !saveCurrent()) {
            return;
        }
        List<String> backupSelected = new ArrayList<>(selectedNote.links);
        List<String> backupOther = new ArrayList<>(other.links);

        if (areConnected(selectedNote, other)) {
            selectedNote.links.remove(other.id);
            other.links.remove(selectedNote.id);
        } else {
            selectedNote.links.add(other.id);
        }

        if (!persistNotes()) {
            selectedNote.links = backupSelected;
            other.links = backupOther;
            return;
        }
        refreshRelations();
        renderMapIfActive();
        statusLabel.setText("Связи сохранены");
    }

    private void refreshRelations() {
        searchService.related.cancel();
        relationsListBox.getChildren().clear();
        if (selectedNote == null || !relationsPane.isExpanded() || isOnMapTab()) {
            return;
        }

        appendManualLinksSection();
        appendAddLinkControls();
        appendSuggestedLinksSection();
    }

    private void appendManualLinksSection() {
        List<Note> linkedNotes = notes.stream()
                .filter(n -> n != selectedNote && areConnected(selectedNote, n))
                .toList();
        relationsListBox.getChildren().add(styledLabel("ДОБАВЛЕННЫЕ · " + linkedNotes.size(), "eyebrow"));
        for (Note linked : linkedNotes) {
            Button openButton = new Button(linked.title);
            openButton.setWrapText(true);
            openButton.setMaxWidth(Double.MAX_VALUE);
            openButton.setOnAction(event -> openNoteInEditor(linked));

            Button unlinkButton = new Button("Убрать связь");
            unlinkButton.setOnAction(event -> toggleLink(linked));

            relationsListBox.getChildren().add(new VBox(3, openButton, unlinkButton));
        }
    }

    private void appendAddLinkControls() {
        ComboBox<Note> candidateCombo = new ComboBox<>();
        candidateCombo.getItems().addAll(
                notes.stream().filter(n -> n != selectedNote && !areConnected(selectedNote, n)).toList()
        );
        candidateCombo.setPromptText("Выбрать заметку");
        candidateCombo.setMaxWidth(220);

        Button addLinkButton = new Button("+ Добавить связь");
        addLinkButton.setOnAction(event -> {
            Note chosen = candidateCombo.getValue();
            if (chosen != null) {
                toggleLink(chosen);
            }
        });

        relationsListBox.getChildren().addAll(candidateCombo, addLinkButton);
    }

    private void appendSuggestedLinksSection() {
        relationsListBox.getChildren().add(styledLabel("ПОХОЖИЕ ПО СМЫСЛУ", "eyebrow"));
        Label statusHint = styledLabel("Подбираю похожие заметки…", "subtle");
        statusHint.setWrapText(true);
        relationsListBox.getChildren().add(statusHint);

        Map<String, Note> candidates = new HashMap<>();
        for (Note candidate : notes) {
            if (candidate != selectedNote && !areConnected(selectedNote, candidate)) {
                candidates.put(candidate.id, candidate);
            }
        }
        if (candidates.isEmpty()) {
            statusHint.setText("Новых кандидатов нет");
            return;
        }

        searchService.related.run(
                selectedNote.text(),
                notes,
                null,
                hits -> {
                    int shown = 0;

                    for (var hit : hits) {
                        Note candidate = candidates.get(hit.id());
                        if (candidate == null || hit.score() < MIN_SIMILARITY_SCORE) {
                            continue;
                        }

                        if (shown < 3) {
                            Label titleLbl = styledLabel(
                                    String.format(java.util.Locale.ROOT, "%s (%.2f)", candidate.title, hit.score()),
                                    "field-label"
                            );
                            titleLbl.setWrapText(true);
                            Button linkBtn = new Button("Связать");
                            linkBtn.setOnAction(event -> toggleLink(candidate));
                            relationsListBox.getChildren().add(new HBox(10, linkBtn, titleLbl));
                            shown++;
                        }
                    }

                    if (shown == 0) {
                        statusHint.setText("Новых кандидатов нет");
                    } else {
                        relationsListBox.getChildren().remove(statusHint);
                    }
                },
                statusHint::setText
        );
    }

    private void selectFromMap(Note note) {
        if (!saveCurrent()) {
            return;
        }
        selectNote(note);
        syncSelectionWithList();
        if (notesListView.getItems().contains(note)) {
            notesListView.scrollTo(note);
        }
    }

    private void openNoteInEditor(Note note) {
        if (!saveCurrent()) {
            return;
        }
        searchField.clear();
        selectFromMap(note);
        mainTabPane.getSelectionModel().select(0);
    }

    private boolean isOnMapTab() {
        return mainTabPane.getSelectionModel().getSelectedIndex() == 1;
    }

    private void renderMapIfActive() {
        if (isOnMapTab() && mapTabContentController != null) {
            mapTabContentController.updateGraph(notes, selectedNote);
        }
    }

    public void shutdown() {
        searchDebounce.stop();
        autoSaveDebounce.stop();
        searchService.close();
    }

    private static Label styledLabel(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static String messageOf(Exception ex) {
        return ex.getMessage() == null ? ex.toString() : ex.getMessage();
    }

    private void applyTheme(boolean enableDark) {
        this.darkTheme = enableDark;
        if (rootPane != null) {
            if (enableDark) {
                if (!rootPane.getStyleClass().contains("dark-theme")) {
                    rootPane.getStyleClass().add("dark-theme");
                }
            } else {
                rootPane.getStyleClass().remove("dark-theme");
            }
        }
        if (themeToggleButton != null) {
            themeToggleButton.setText(enableDark ? "Светлая тема" : "Тёмная тема");
        }
        if (mapTabContentController != null) {
            mapTabContentController.setDarkTheme(enableDark);
        }
    }

    private void finishAutoLink(String message, boolean changed) {
        autoLinkingInProgress = false;
        setLinkNotesBusy(false);
        statusLabel.setText(message);
        openMapTab();
        renderMapIfActive();
        if (changed) {
            refreshRelations();
        }
    }

    private void setLinkNotesBusy(boolean busy) {
        if (linkNotesButton != null) {
            linkNotesButton.setDisable(busy);
        }
    }

    private void openMapTab() {
        mainTabPane.getSelectionModel().select(1);
    }
}