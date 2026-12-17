package com.example.demo.controller;

import com.example.demo.model.MapLayout;
import com.example.demo.model.MapLayout.Edge;
import com.example.demo.model.Note;
import com.example.demo.util.UiDialogs;
import com.example.demo.view.NoteMapCanvas;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;

import static com.example.demo.model.MapLayout.CARD_HEIGHT;
import static com.example.demo.model.MapLayout.CARD_WIDTH;

public final class MapTabController {
    @FXML
    private VBox rootPane;
    @FXML
    private ToggleButton linkModeButton;
    @FXML
    private Button zoomPercentButton;
    @FXML
    private Pane canvasContainer;
    @FXML
    private Label summaryLabel;
    @FXML
    private Label hintLabel;

    private final NoteMapCanvas canvas = new NoteMapCanvas();
    private final Tooltip hoverTooltip = new Tooltip();
    private final ContextMenu contextMenu = new ContextMenu();

    private Consumer<Note> onSelectNote;
    private Consumer<Note> onOpenNote;
    private Consumer<Note> onToggleLink;
    private BiConsumer<Double, Double> onCreateNoteAt;
    private Runnable onSaveLayout;

    private List<Note> notes = List.of();
    private final Set<Note> neighbors = new HashSet<>();
    private List<Edge> edges = List.of();
    private Note selected;
    private Note draggedNote;
    private boolean movedDuringDrag;
    private boolean firstView = true;

    private double scale = 1.0;
    private double offsetX;
    private double offsetY;
    private double dragStartMouseX;
    private double dragStartMouseY;
    private double dragStartValueX;
    private double dragStartValueY;

    @FXML
    private void initialize() {
        canvas.widthProperty().bind(canvasContainer.widthProperty());
        canvas.heightProperty().bind(canvasContainer.heightProperty());
        canvas.widthProperty().addListener(obs -> handleCanvasResize());
        canvas.heightProperty().addListener(obs -> handleCanvasResize());
        canvasContainer.getChildren().add(canvas);

        linkModeButton.setId("linkMode");
        linkModeButton.selectedProperty().addListener((obs, oldVal, newVal) -> updateDescriptions());

        hoverTooltip.setText("");
        hoverTooltip.setWrapText(true);
        hoverTooltip.setMaxWidth(360);

        bindEvents();
        updateDescriptions();
    }

    public void configure(
            Consumer<Note> onSelectNote,
            Consumer<Note> onOpenNote,
            Consumer<Note> onToggleLink,
            BiConsumer<Double, Double> onCreateNoteAt,
            Runnable onSaveLayout
    ) {
        this.onSelectNote = onSelectNote;
        this.onOpenNote = onOpenNote;
        this.onToggleLink = onToggleLink;
        this.onCreateNoteAt = onCreateNoteAt;
        this.onSaveLayout = onSaveLayout;
    }

    private void bindEvents() {
        canvas.setOnMouseExited(event -> hoverTooltip.hide());
        canvas.setOnMouseMoved(this::handleMouseMove);
        canvas.setOnScroll(this::handleScroll);
        canvas.setOnZoom(this::handleZoomGesture);
        canvas.setOnMousePressed(this::handleMousePressed);
        canvas.setOnMouseDragged(this::handleMouseDragged);
        canvas.setOnMouseReleased(this::handleMouseReleased);
        canvas.setOnContextMenuRequested(this::handleContextMenu);

        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                linkModeButton.setSelected(false);
            }
        });
    }

    public void updateGraph(List<Note> allNotes, Note currentSelected) {
        this.notes = List.copyOf(allNotes);
        this.selected = currentSelected;

        if (selected == null || notes.size() < 2) {
            linkModeButton.setSelected(false);
        }
        linkModeButton.setDisable(selected == null || notes.size() < 2);

        this.edges = MapLayout.edges(notes);
        rebuildNeighbors();
        ensureNodePositions();
        updateDescriptions();

        if (notes.isEmpty()) {
            firstView = true;
        }
        handleCanvasResize();
    }

    private void rebuildNeighbors() {
        neighbors.clear();
        if (selected == null) {
            return;
        }
        for (Edge edge : edges) {
            if (edge.a() == selected) {
                neighbors.add(edge.b());
            } else if (edge.b() == selected) {
                neighbors.add(edge.a());
            }
        }
    }

    private void ensureNodePositions() {
        boolean anyMissing = notes.stream().anyMatch(note -> !MapLayout.isPlaced(note));
        if (!anyMissing) {
            return;
        }
        if (notes.stream().noneMatch(MapLayout::isPlaced)) {
            MapLayout.arrange(notes);
        } else {
            double centerWorldX = canvas.toWorldX(canvas.centerX());
            double centerWorldY = canvas.toWorldY(canvas.centerY());
            for (Note note : notes) {
                if (!MapLayout.isPlaced(note)) {
                    MapLayout.placeNear(note, notes, centerWorldX, centerWorldY);
                }
            }
        }
        if (onSaveLayout != null) {
            onSaveLayout.run();
        }
    }

    public void reveal(Note note) {
        if (note == null || !MapLayout.isPlaced(note)) {
            return;
        }
        if (scale < 0.6) {
            scale = 1.0;
        }
        offsetX = canvas.centerX() - note.mapX * scale;
        offsetY = canvas.centerY() - note.mapY * scale;
        redraw();
    }

    public void showIfOutside(Note note) {
        if (note == null || !MapLayout.isPlaced(note)) {
            return;
        }
        double sx = canvas.toScreenX(note.mapX);
        double sy = canvas.toScreenY(note.mapY);
        if (sx < 0 || sy < 0 || sx > canvas.getWidth() || sy > canvas.getHeight()) {
            reveal(note);
        }
    }

    public void endLinkingMode() {
        linkModeButton.setSelected(false);
    }

    public void createNoteAtCenter() {
        if (onCreateNoteAt != null) {
            onCreateNoteAt.accept(canvas.toWorldX(canvas.centerX()), canvas.toWorldY(canvas.centerY()));
        }
    }

    @FXML
    private void onCreateAtCenter() {
        createNoteAtCenter();
    }

    @FXML
    private void onZoomIn() {
        zoomAt(scale * 1.2, canvas.centerX(), canvas.centerY());
    }

    @FXML
    private void onZoomOut() {
        zoomAt(scale / 1.2, canvas.centerX(), canvas.centerY());
    }

    @FXML
    private void onResetZoom() {
        zoomAt(1.0, canvas.centerX(), canvas.centerY());
    }

    @FXML
    private void onFitAll() {
        fitAllNodes();
    }

    @FXML
    private void onArrange() {
        if (notes.isEmpty()) {
            return;
        }
        var window = rootPane.getScene() != null ? rootPane.getScene().getWindow() : null;
        boolean confirmed = UiDialogs.confirm(
                window,
                "Упорядочить карту",
                "Разместить связанные заметки рядом? Текущее расположение заменится."
        );
        if (!confirmed) {
            return;
        }
        MapLayout.arrange(notes);
        if (onSaveLayout != null) {
            onSaveLayout.run();
        }
        fitAllNodes();
    }

    private void handleCanvasResize() {
        if (firstView && !notes.isEmpty() && canvas.centerX() > 0 && canvas.centerY() > 0) {
            fitAllNodes();
        } else {
            redraw();
        }
    }

    private void zoomAt(double nextScale, double pivotX, double pivotY) {
        double worldX = canvas.toWorldX(pivotX);
        double worldY = canvas.toWorldY(pivotY);
        scale = Math.max(0.005, Math.min(4.0, nextScale));
        offsetX = pivotX - worldX * scale;
        offsetY = pivotY - worldY * scale;
        redraw();
    }

    private void fitAllNodes() {
        if (notes.isEmpty() || canvas.centerX() <= 0 || canvas.centerY() <= 0) {
            return;
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (Note note : notes) {
            if (!MapLayout.isPlaced(note)) {
                continue;
            }
            minX = Math.min(minX, note.mapX);
            maxX = Math.max(maxX, note.mapX);
            minY = Math.min(minY, note.mapY);
            maxY = Math.max(maxY, note.mapY);
        }
        if (!Double.isFinite(minX)) {
            return;
        }

        double availW = Math.max(1.0, canvas.getWidth() - 48.0);
        double availH = Math.max(1.0, canvas.getHeight() - 48.0);
        double spanW = Math.max(1.0, maxX - minX + CARD_WIDTH);
        double spanH = Math.max(1.0, maxY - minY + CARD_HEIGHT);

        scale = Math.max(0.000001, Math.min(1.0, Math.min(availW / spanW, availH / spanH)));
        offsetX = canvas.centerX() - (minX + maxX) * scale / 2.0;
        offsetY = canvas.centerY() - (minY + maxY) * scale / 2.0;
        firstView = false;
        redraw();
    }

    private void handleMouseMove(MouseEvent event) {
        Note hit = noteAtScreen(event.getX(), event.getY());
        String labelText = hit == null ? "" : displayName(hit);
        if (!labelText.equals(hoverTooltip.getText())) {
            hoverTooltip.hide();
            Tooltip.uninstall(canvas, hoverTooltip);
            hoverTooltip.setText(labelText);
            if (hit != null) {
                Tooltip.install(canvas, hoverTooltip);
            }
        }
        canvas.setCursor(hit == null ? Cursor.OPEN_HAND : Cursor.HAND);
    }

    private void handleScroll(ScrollEvent event) {
        zoomAt(scale * Math.pow(1.2, event.getDeltaY() / 40.0), event.getX(), event.getY());
        event.consume();
    }

    private void handleZoomGesture(ZoomEvent event) {
        zoomAt(scale * event.getZoomFactor(), event.getX(), event.getY());
        event.consume();
    }

    private void handleMousePressed(MouseEvent event) {
        contextMenu.hide();
        hoverTooltip.hide();
        canvas.requestFocus();
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }

        dragStartMouseX = event.getX();
        dragStartMouseY = event.getY();
        draggedNote = noteAtScreen(dragStartMouseX, dragStartMouseY);
        movedDuringDrag = false;
        dragStartValueX = draggedNote == null ? offsetX : draggedNote.mapX;
        dragStartValueY = draggedNote == null ? offsetY : draggedNote.mapY;
    }

    private void handleMouseDragged(MouseEvent event) {
        if (!event.isPrimaryButtonDown()) {
            return;
        }
        double dx = event.getX() - dragStartMouseX;
        double dy = event.getY() - dragStartMouseY;
        if (!movedDuringDrag && Math.hypot(dx, dy) < 4.0) {
            return;
        }
        movedDuringDrag = true;
        canvas.setCursor(Cursor.CLOSED_HAND);

        if (draggedNote == null) {
            offsetX = dragStartValueX + dx;
            offsetY = dragStartValueY + dy;
        } else {
            draggedNote.mapX = dragStartValueX + dx / scale;
            draggedNote.mapY = dragStartValueY + dy / scale;
        }
        redraw();
    }

    private void handleMouseReleased(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        Note target = draggedNote;
        draggedNote = null;
        canvas.setCursor(Cursor.OPEN_HAND);

        if (movedDuringDrag) {
            if (target != null && onSaveLayout != null) {
                onSaveLayout.run();
            }
            return;
        }

        if (target == null) {
            if (linkModeButton.isSelected()) {
                endLinkingMode();
            } else if (event.getClickCount() == 2 && onCreateNoteAt != null) {
                onCreateNoteAt.accept(canvas.toWorldX(event.getX()), canvas.toWorldY(event.getY()));
            }
            return;
        }

        if (linkModeButton.isSelected()) {
            if (target != selected && !isConnectedToSelected(target) && onToggleLink != null) {
                onToggleLink.accept(target);
            }
        } else if (event.getClickCount() == 2 && onOpenNote != null) {
            onOpenNote.accept(target);
        } else if (onSelectNote != null) {
            onSelectNote.accept(target);
        }
    }

    private void handleContextMenu(ContextMenuEvent event) {
        Note target = noteAtScreen(event.getX(), event.getY());
        contextMenu.getItems().clear();

        if (target == null) {
            MenuItem addHere = new MenuItem("Новая заметка здесь");
            double wx = canvas.toWorldX(event.getX());
            double wy = canvas.toWorldY(event.getY());
            addHere.setOnAction(action -> {
                if (onCreateNoteAt != null) {
                    onCreateNoteAt.accept(wx, wy);
                }
            });
            contextMenu.getItems().add(addHere);
        } else {
            MenuItem openItem = new MenuItem("Открыть заметку");
            openItem.setOnAction(action -> {
                if (onOpenNote != null) {
                    onOpenNote.accept(target);
                }
            });
            contextMenu.getItems().add(openItem);

            if (selected != null && selected != target) {
                String label = (isConnectedToSelected(target) ? "Убрать связь с «" : "Связать с «")
                        + displayName(selected) + "»";
                MenuItem linkItem = new MenuItem(label);
                linkItem.setOnAction(action -> {
                    if (onToggleLink != null) {
                        onToggleLink.accept(target);
                    }
                });
                contextMenu.getItems().add(linkItem);
            }
        }

        contextMenu.show(canvas, event.getScreenX(), event.getScreenY());
        event.consume();
    }

    private Note noteAtScreen(double screenX, double screenY) {
        double wx = canvas.toWorldX(screenX);
        double wy = canvas.toWorldY(screenY);
        if (selected != null && isInsideCard(selected, wx, wy)) {
            return selected;
        }
        for (int i = notes.size() - 1; i >= 0; i--) {
            Note candidate = notes.get(i);
            if (isInsideCard(candidate, wx, wy)) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean isInsideCard(Note note, double worldX, double worldY) {
        if (!MapLayout.isPlaced(note)) {
            return false;
        }
        return Math.abs(worldX - note.mapX) <= CARD_WIDTH / 2.0
                && Math.abs(worldY - note.mapY) <= CARD_HEIGHT / 2.0;
    }

    private boolean isConnectedToSelected(Note other) {
        return selected != null
                && (selected.links.contains(other.id) || other.links.contains(selected.id));
    }

    private static String displayName(Note note) {
        return note.title.isBlank() ? "Без названия" : note.title;
    }

    private void updateDescriptions() {
        String selectedPart = selected == null ? "" : "     Выбрано «" + displayName(selected) + "»";
        summaryLabel.setText("Заметок " + notes.size() + "     Связей " + edges.size() + selectedPart);
        hintLabel.setText(linkModeButton.isSelected()
                ? "Нажимайте на заметки, чтобы связать их с выбранной. Для выхода нажмите «Связать» ещё раз или Esc."
                : "Колесо меняет масштаб. Перетаскивайте карточки или фон. Двойной щелчок открывает заметку или создаёт новую на пустом месте. Правая кнопка открывает меню связей.");
    }

    private void redraw() {
        String percentLabel = scale < 0.01 ? "< 1%" : Math.round(scale * 100) + "%";
        if (!percentLabel.equals(zoomPercentButton.getText())) {
            zoomPercentButton.setText(percentLabel);
        }
        canvas.setViewport(scale, offsetX, offsetY);
        canvas.setGraphData(notes, edges, neighbors, selected);
        canvas.render();
    }

    public void setDarkTheme(boolean darkTheme) {
        canvas.setDarkTheme(darkTheme);
        redraw();
    }
}