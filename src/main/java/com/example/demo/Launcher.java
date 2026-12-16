package com.example.demo;

import java.nio.file.Path;
import javafx.application.Application;

public final class Launcher {
    private Launcher() {
    }

    public static void main(String[] args) {
        System.setProperty("javafx.cachedir", Path.of("data/javafx-cache").toAbsolutePath().toString());
        System.setProperty("ai.djl.offline", "true");
        System.setProperty("OPT_OUT_TRACKING", "true");
        Application.launch(CognitiveMapApp.class, args);
    }
}

/*
Можно ли выложить текущую версию проекта на github? Я умею работать с git, но такой проект со сложной архитектурой я никогда не выкладывал и не собирал, поэтому у меня есть много вопросов, с чего вообще начать, какие файлы и папки есть смысл положить в .gitignore и так далее
 */
