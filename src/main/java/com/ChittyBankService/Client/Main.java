package com.ChittyBankService.Client;

import java.io.IOException;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestTemplate;

import com.ChittyBankService.Model.Account;
import com.ChittyBankService.Model.Bank;
import com.ChittyBankService.Model.Branch;
import com.ChittyBankService.Model.Customer;
import com.ChittyBankService.Model.Ticker;

import javafx.application.Application;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.fxml.FXMLLoader;

public class Main extends Application {
	static Stage stage;
	static BorderPane Layout;

	private static final RestTemplate API = new RestTemplateBuilder()
			.rootUri(System.getenv().getOrDefault("CHITTY_BANK_SERVER_URL", "http://localhost:8080")
					.replaceFirst("/+$", ""))
			.build();

	public static void main(String[] args) {
		launch(args);
	}

	public static Bank restPost() {
		return postJson("/bank", null, Bank.class);
	}

	@Override
	public void start(Stage stage) throws IOException {
		this.stage = stage;
		showStage("View/MainWindow.fxml", "Chitty Chitty Bank");
		loadView("View/LoginView.fxml");
	}

	public void showStage(String resource, String title) throws IOException {
		FXMLLoader loader = new FXMLLoader();
		loader.setLocation(Main.class.getResource(resource));
		Layout = loader.load();
		Scene scene = new Scene(Layout);
		stage.setTitle(title);
		stage.setScene(scene);
		stage.show();
	}

	public static void showDialog(String resource, String title) throws IOException {
		// @TODO move string parameters to enum class
		FXMLLoader loader = new FXMLLoader();
		loader.setLocation(Main.class.getResource(resource));
		Stage dialog = new Stage();
		Scene scene = new Scene(loader.load());
		dialog.setTitle(title);
		dialog.initModality(Modality.WINDOW_MODAL);
		dialog.initOwner(stage);
		dialog.setScene(scene);
		dialog.showAndWait();
	}

	public static void loadView(String resource) throws IOException {
		FXMLLoader loader = new FXMLLoader();
		loader.setLocation(Main.class.getResource(resource));
		Layout.setCenter(loader.load());
	}

	public static void postTransaction(Account account) {
		postJson("/account/save", account, Void.class);
	}

	public static void postCustomer(Customer customer) {
		postJson("/customer/save", customer, Void.class);
	}

	public static void postBranch(Branch branch) {
		postJson("/branch/save", branch, Void.class);
	}

	public static Ticker[] getTickers() {
		return postJson("/ticker", null, Ticker[].class);
	}

	private static <T> T postJson(String path, Object body, Class<T> responseType) {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		return API.postForObject(path, new HttpEntity<>(body, headers), responseType);
	}

}
