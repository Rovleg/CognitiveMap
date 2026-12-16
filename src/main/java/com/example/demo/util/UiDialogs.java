package com.example.demo.util;

import java.util.Optional;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Window;

public final class UiDialogs {
    private UiDialogs() {
    }

    public static void showError(Window owner, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        alert.setHeaderText(header);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.showAndWait();
    }

    public static boolean confirm(Window owner, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText(header);
        if (owner != null) {
            alert.initOwner(owner);
        }
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    public static Optional<String> promptText(Window owner, String title, String header, String label, String defaultValue) {
        TextInputDialog dialog = new TextInputDialog(defaultValue);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(label);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        return dialog.showAndWait()
                .map(String::trim)
                .filter(text -> !text.isEmpty());
    }

    public static String formatShortDateTime(String isoValue) {
        if (isoValue == null) {
            return "—";
        }
        String normalized = isoValue.replace('T', ' ');
        return normalized.substring(0, Math.min(16, normalized.length()));
    }
}