import java.util.Iterator;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Window;

/** Drives the real packaged application from its JavaFX thread during the smoke test. */
public class ClientSmoke {
    public static void premain(String args) {
        Thread startup = new Thread(() -> {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (System.nanoTime() < deadline) {
                try {
                    Platform.runLater(ClientSmoke::checkLogin);
                    return;
                } catch (IllegalStateException toolkitStarting) {
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException interrupted) {
                        return;
                    }
                }
            }
        });
        startup.setDaemon(true);
        startup.start();
    }

    // JavaFX 8 exposes its window iterator through this deprecated method.
    @SuppressWarnings("deprecation")
    private static Scene windowWith(String selector) {
        Iterator<Window> windows = Window.impl_getWindows();
        while (windows.hasNext()) {
            Window window = windows.next();
            Scene scene = window.getScene();
            if (window.isShowing() && scene != null && scene.lookup(selector) != null) {
                return scene;
            }
        }
        return null;
    }

    private static <T> void select(ComboBox<T> box, String label) {
        for (T item : box.getItems()) {
            if (label.equals(box.getConverter().toString(item))) {
                box.getSelectionModel().select(item);
                return;
            }
        }
        throw new AssertionError("Missing combo box item: " + label);
    }

    private static void checkLogin() {
        try {
            Scene scene = windowWith("#enter");
            if (scene == null) {
                javafx.animation.PauseTransition retry =
                        new javafx.animation.PauseTransition(javafx.util.Duration.millis(100));
                retry.setOnFinished(event -> Platform.runLater(ClientSmoke::checkLogin));
                retry.play();
                return;
            }
            select((ComboBox<?>) scene.lookup("#branchCombo"), "Oil platform-Kiosk");
            select((ComboBox<?>) scene.lookup("#employeeCombo"), "LaRevar");
            ((Button) scene.lookup("#enter")).fire();
            scene.getRoot().applyCss();
            TextField dni = (TextField) scene.lookup("#dniInput");
            Button find = (Button) scene.lookup("#findcustomerbtn");
            Button deposit = (Button) scene.lookup("#depositbtn");
            dni.setText("missing");
            find.fire();
            if (!deposit.isDisabled()) {
                throw new AssertionError("Unknown customer enabled deposits");
            }
            dni.setText("234");
            find.fire();
            if (deposit.isDisabled()) {
                throw new AssertionError("Customer 234 could not be selected");
            }
            // The deposit dialog enters a nested event loop until closed.
            Platform.runLater(ClientSmoke::checkAccount);
            deposit.fire();
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private static <T> String selectedLabel(ComboBox<T> box) {
        return box.getConverter().toString(box.getValue());
    }

    private static void checkAccount() {
        try {
            Scene dialog = windowWith("#balanceLabel");
            Label balance = (Label) dialog.lookup("#balanceLabel");
            ComboBox<?> account = (ComboBox<?>) dialog.lookup("#accountCombo");
            if (!selectedLabel(account).endsWith(" EUR") || Double.parseDouble(balance.getText()) != 9000) {
                throw new AssertionError("Expected the seeded EUR account balance of 9000");
            }
            System.out.println("Desktop smoke passed: LaRevar / DNI 234 / EUR 9000");
            System.exit(0);
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private static void fail(Throwable failure) {
        failure.printStackTrace();
        System.exit(1);
    }
}
