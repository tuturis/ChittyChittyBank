package com.ChittyBankService.Client;

import java.io.IOException;
import java.util.function.Function;

import com.ChittyBankService.Client.View.LoginController;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;

public class Main extends Application {
    private Stage stage;
    private BorderPane layout;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage primary) throws IOException {
        stage = primary;
        layout = FXMLLoader.load(Main.class.getResource("View/MainWindow.fxml"));
        stage.setTitle("Chitty Chitty Bank");
        stage.setScene(new Scene(layout));
        showView("LoginView.fxml", new LoginController(this, new TellerClient()));
        stage.show();
    }

    public void showView(String resource, Object controller) throws IOException {
        layout.setCenter(load(resource, controller));
    }

    public void dialog(String resource, String title, Object controller, String focusId) throws IOException {
        Stage dialog = new Stage();
        Scene scene = new Scene(load(resource, controller));
        dialog.setTitle(title);
        dialog.initOwner(stage);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setScene(scene);
        dialog.setOnShown(event -> Platform.runLater(() -> scene.lookup("#" + focusId).requestFocus()));
        dialog.showAndWait();
    }

    private Parent load(String resource, Object controller) throws IOException {
        FXMLLoader loader = new FXMLLoader(Main.class.getResource("View/" + resource));
        loader.setController(controller);
        return loader.load();
    }

    public static <T> StringConverter<T> label(Function<T, String> display) {
        return new StringConverter<T>() {
            @Override public String toString(T value) { return value == null ? "" : display.apply(value); }
            @Override public T fromString(String value) { throw new UnsupportedOperationException(); }
        };
    }
}
