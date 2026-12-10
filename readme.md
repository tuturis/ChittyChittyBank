# Chitty Chitty Bank

Chitty Chitty Bank is a desktop teller demo. Choose a branch and employee, find a customer by DNI, and work with their accounts. The JavaFX client has dialogs for opening an account, making deposits and withdrawals, and exchanging currencies using the bank's stored rate and the branch fee. The employee selector uses the demo data and has no password check. [Teller screens and controllers](src/main/java/com/ChittyBankService/Client/View)

## What’s in the repository

| Component | Role |
| --- | --- |
| [JavaFX client](src/main/java/com/ChittyBankService/Client) | Loads FXML screens and sends HTTP requests to the server. |
| [REST controllers](src/main/java/com/ChittyBankService/Controller) | Handle requests for the bank, branches, customers, accounts, transactions, employees and currency tickers. |
| [Teller operations](src/main/java/com/ChittyBankService/Teller) | Look up customers by DNI, post account entries and settle foreign cash against an office's inventory. |
| [Domain model](src/main/java/com/ChittyBankService/Model) and [repositories](src/main/java/com/ChittyBankService/Repository) | Map the banking records to MySQL using JPA. |
| [Design files](Model) | Contain the StarUML model and early screen mockups. |

## Use the teller in your browser with GitHub Codespaces

1. Open a Codespace on the branch containing this setup. If you already have one, check out the updated branch and choose **Codespaces: Rebuild Container** from the Command Palette. MySQL and the desktop start with the dev container. [Codespaces configuration](.devcontainer/devcontainer.json) · [Compose services](.devcontainer/compose.yaml)
2. Start the teller from the repository root in the Codespace terminal.

   ```sh
   ./scripts/start-teller.sh
   ```

   Leave this terminal open. The launcher builds both JARs, waits for the server to reach MySQL, and opens the JavaFX client on the shared desktop. [Launcher](scripts/start-teller.sh)
3. In **Ports**, open **Teller desktop** (port **6080**, visibility **Private**) using the globe icon. Click **Connect** and enter the desktop password `vscode`. Both JARs run inside the Codespace. [Desktop connection guide](https://github.com/devcontainers/features/tree/main/src/desktop-lite)
4. On a fresh database, choose **Oil platform-Kiosk** and **LaRevar**, click **Enter**, find DNI **234**, then open **Deposit**. The EUR account starts at **9,000**. [Sample data](src/main/java/com/ChittyBankService/Controller/IndexController.java)

Press **Ctrl+C** in the launcher terminal to close both JARs. Run the same command to reopen them. Your demo data stays in the MySQL volume when the Codespace stops and resumes. A full rebuild or deletion of the Codespace can remove the volume. [GitHub rebuild and persistence guide](https://docs.github.com/en/codespaces/developing-in-a-codespace/rebuilding-the-container-in-a-codespace)

## Try a teller transaction

Find a customer by DNI to see **Transactions** beneath their name. Scroll the list to see older entries across their accounts. Each row shows the posting time, account, description and signed amount with currency. [Customer screen](src/main/java/com/ChittyBankService/Client/View/MainView.fxml)

1. Choose **Add New Customer**, enter a name and a unique DNI, and register with at least **€1,000**. The teller selects the new customer. Use **Open Account** to open another EUR account with the same minimum. You can find the customer by DNI from another office. [Onboarding and lookup tests](src/test/java/com/ChittyBankService/TellerWorkflowsTest.java)
2. Choose **Deposit** or **Withdraw**, select the account, and enter an amount such as **12.34**. The dialog shows the saved balance after posting. You can withdraw the full balance. If the amount exceeds it, the dialog keeps your entry and explains the refusal. [Packaged desktop checks](scripts/ClientSmoke.java)
3. Choose **Exchange** to buy foreign notes from the office or sell them back. Choose your EUR account, direction and foreign quantity, then request a quote. Review the rate, office fee and final EUR amount before confirming. The seeded office holds GBP. In the coursework CAD example, 1,000 CAD at €0.679479 per CAD with a 2.5% fee costs **€696.47** to buy and pays **€662.49** to sell. [Exchange tests](src/test/java/com/ChittyBankService/TellerWorkflowsTest.java) · [Original project statement](ChittychittyBank_Statement.pdf)

## Build the JARs locally or in GitHub Codespaces

Open the repository in a Codespace and run the first command below. For a local checkout, install **Liberica JDK 8 Full** for your operating system, set `JAVA_HOME` to that JDK, and put its `bin` directory on `PATH`. The Full edition includes JavaFX. The wrapper downloads Maven and the build runs its tests against an in-memory database. [Liberica JDK installation guide](https://docs.bell-sw.com/liberica-jdk/8u502b9/general/install-guide/) · [Codespaces configuration](.devcontainer/devcontainer.json) · [Maven build](pom.xml)

```sh
./mvnw clean verify
```

In Windows PowerShell, run `.\mvnw.cmd clean verify`. The runnable files are `target/ChittyChittyBank-0.0.1-server.jar` and `target/ChittyChittyBank-0.0.1-client.jar`. A successful pull request build also offers both files in the **chitty-chitty-bank-jars** artifact on its GitHub Actions run page.

## Run the teller demo locally

1. Start MySQL and create the `chittydb` database. Hibernate creates the tables on server startup. For a fresh local MySQL 5.7 instance with the demo settings, run the following Docker command and wait for MySQL to report it is ready for connections. [Server settings](src/main/resources/application-server.properties)

   ```sh
   docker run --name chitty-bank-mysql -p 127.0.0.1:3306:3306 -e MYSQL_RANDOM_ROOT_PASSWORD=yes -e MYSQL_DATABASE=chittydb -e MYSQL_USER=chitty -e MYSQL_PASSWORD=chittychitty -d mysql:5.7.44
   ```

   To use an existing database, set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` in the server terminal. The database user needs permission to create and alter tables and to read and write the demo data. The upgrade widens the stored rate and office fee columns. [Populated MySQL upgrade check](scripts/test-teller-upgrade.sh)

2. From the repository root, start the server. Its default port is 8080.

   ```sh
   java -jar target/ChittyChittyBank-0.0.1-server.jar
   ```

3. In a second terminal on a graphical desktop, start the client. If the server is elsewhere, set `CHITTY_BANK_SERVER_URL` in this terminal. It defaults to `http://localhost:8080`. For a server running in Codespaces, forward its port to your desktop and use the local forwarded address. [Client launcher](src/main/java/com/ChittyBankService/Client/Main.java)

   ```sh
   java -jar target/ChittyChittyBank-0.0.1-client.jar
   ```

4. On a fresh database, choose **Oil platform-Kiosk** and **LaRevar**, click **Enter**, look up DNI **234**, then open **Deposit**. The seeded EUR account shows a balance of **9,000**. Closing the dialog leaves the balance intact. [Sample data](src/main/java/com/ChittyBankService/Controller/IndexController.java)

## Project background

Artūras Sotničenko developed this project during his 2017/2018 Erasmus+ spring stay at the University of the Basque Country (UPV/EHU), for a Software Engineering class supervised by Jesús Ibáñez Martínez-Conde. The coursework covers requirements, use-case and domain modeling, and the Java implementation. [Original project statement](ChittychittyBank_Statement.pdf) · [StarUML model](Model/ChittChittyDiagrams.mdj)
