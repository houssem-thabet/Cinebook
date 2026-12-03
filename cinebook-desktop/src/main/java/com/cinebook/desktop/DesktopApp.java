package com.cinebook.desktop;

import com.cinebook.common.TcpClient;
import javafx.application.*;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.io.IOException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.function.*;
import static com.cinebook.common.Protocol.*;

abstract class DesktopApp extends Application {
    private final ExecutorService network = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    String host=System.getProperty("cinebook.host","127.0.0.1");
    int port=Integer.getInteger("cinebook.tcp",5000);
    String token="", username="";
    private TcpClient client;
    private long view;
    private int inFlight;
    Stage stage;
    BorderPane frame;
    VBox content;
    Label feedback;
    boolean admin;

    @Override public void start(Stage stage) {
        this.stage=stage;
        frame=new BorderPane();
        frame.getStyleClass().add("frame");
        var scene=new Scene(frame,1150,710);
        scene.getStylesheets().add(getClass().getResource("/cinebook.css").toExternalForm());
        stage.setTitle(admin?"CineBook | Administration":"CineBook | Cinema");
        stage.setMinWidth(880);
        stage.setMinHeight(620);
        stage.setScene(scene);
        client=new TcpClient(host,port);
        splash();
        stage.show();
    }

    private void splash() {
        var loading=new ProgressIndicator();
        loading.setMaxSize(32,32);
        VBox identity=new VBox(14,label("CINEBOOK","brand"),
            label(admin?"Cinema administration":"Your Cinema Experience Starts Here","section"),loading);
        identity.setAlignment(Pos.CENTER);
        frame.setCenter(identity);
        var ready=new javafx.animation.PauseTransition(javafx.util.Duration.millis(450));
        ready.setOnFinished(event -> login());
        ready.play();
    }

    abstract void signedIn();
    void sessionEnded() {}
    abstract void navigation(HBox bar);

    void render(String title,String subtitle) {
        view++;
        var brand=label("CINEBOOK","brand");
        HBox top=new HBox(14,brand);
        top.getStyleClass().add("navigation");
        top.setAlignment(Pos.CENTER_LEFT);
        Region spacer=new Region();
        HBox.setHgrow(spacer,Priority.ALWAYS);
        top.getChildren().add(spacer);
        if (!token.isEmpty()) {
            navigation(top);
            top.getChildren().add(button("Sign out",() -> request(Operation.LOGOUT,r -> signOut())));
        } else top.getChildren().add(button("Connection",this::settings));
        frame.setTop(top);
        content=new VBox(18);
        content.getStyleClass().add("content");
        content.getChildren().add(label(title,"heading"));
        if (!subtitle.isBlank()) content.getChildren().add(label(subtitle,"muted"));
        var scroll=new ScrollPane(content);
        scroll.setFitToWidth(true);
        frame.setCenter(scroll);
        feedback=label("","status");
        feedback.setWrapText(true);
        BorderPane.setMargin(feedback,new Insets(0,24,12,24));
        frame.setBottom(feedback);
    }

    void login() {
        render(admin?"Cinema operations":"Your Cinema Experience Starts Here",
            admin?"Sign in with an administrator account.":"Explore fictional cinema schedules across Tunisia.");
        var user=field("Username");
        var password=new PasswordField();
        password.setPromptText("Password");
        VBox box=panel(label(admin?"Administrator sign in":"Customer sign in","section"),user,password);
        box.setMaxWidth(430);
        Button login=primary("Sign in",() -> request(Operation.LOGIN,r -> {
            String[] row=r.rows()[0];
            token=row[0];
            if (admin != row[2].equals("ADMIN")) {
                request(Operation.LOGOUT,ignored -> {
                    signOut();
                    status("Sign in with a "+(admin?"valid administrator":"customer")+" account.");
                });
                return;
            }
            username=row[1];
            signedIn();
        },user.getText(),password.getText()));
        login.setDefaultButton(true);
        box.getChildren().add(login);
        if (!admin) box.getChildren().add(button("Create an account",this::register));
        content.getChildren().add(box);
    }

    void register() {
        render("Create your account","Choose a password with at least 10 characters.");
        var username=field("Username");
        var email=field("Email");
        var first=field("First name");
        var last=field("Last name");
        var password=new PasswordField();
        password.setPromptText("Password");
        var confirm=new PasswordField();
        confirm.setPromptText("Confirm password");
        var form=panel(username,email,first,last,password,confirm,
            primary("Create account",() -> request(Operation.REGISTER,r -> {
                login();
                status("Account created. You can sign in.");
            },username.getText(),email.getText(),first.getText(),last.getText(),password.getText(),confirm.getText())),
            button("Back to sign in",this::login));
        form.setMaxWidth(480);
        content.getChildren().add(form);
    }

    void settings() {
        render("Connection settings","Enter the central server address and TCP port.");
        var address=field("Server address");
        address.setText(host);
        var portField=field("TCP port");
        portField.setText(Integer.toString(port));
        var box=panel(address,portField,primary("Connect",() -> {
            try {
                int value=Integer.parseInt(portField.getText());
                if (value < 1 || value > 65535 || address.getText().isBlank()) throw new NumberFormatException();
                host=address.getText().strip();
                port=value;
                TcpClient old=client;
                client=new TcpClient(host,port);
                network.execute(old::close);
                signOut();
                request(Operation.MOVIES,r -> status("Connected to "+host+":"+port));
            } catch (NumberFormatException e) { status("Enter a valid address and port."); }
        }));
        box.setMaxWidth(430);
        content.getChildren().add(box);
    }

    void profile() {
        render("Profile","Manage your contact information and password.");
        request(Operation.PROFILE,r -> {
            String[] data=r.rows()[0];
            var first=field("First name"); first.setText(data[2]);
            var last=field("Last name"); last.setText(data[3]);
            var email=field("Email"); email.setText(data[1]);
            var current=new PasswordField(); current.setPromptText("Current password");
            var next=new PasswordField(); next.setPromptText("New password");
            VBox panel=panel(label("@"+data[0],"section"),first,last,email,
                primary("Save profile",() -> request(Operation.UPDATE_PROFILE,x -> status("Profile saved."),
                    first.getText(),last.getText(),email.getText())),
                new Separator(),current,next,
                button("Change password",() -> request(Operation.CHANGE_PASSWORD,x -> {
                    signOut(); status("Password updated. Sign in again.");
                },current.getText(),next.getText())));
            panel.setMaxWidth(500);
            content.getChildren().add(panel);
        });
    }

    void signOut() {
        token="";
        username="";
        sessionEnded();
        login();
    }

    void request(Operation op, Consumer<Response> onSuccess,String... args) {
        request(Request.create(op,token,args),onSuccess,() -> {},true);
    }

    void request(Request command, Consumer<Response> onSuccess,Runnable after,boolean showBusy) {
        request(command,onSuccess,response -> {},after,showBusy);
    }

    void request(Request command, Consumer<Response> onSuccess,Consumer<Response> onFailure,Runnable after,boolean showBusy) {
        long origin=view;
        TcpClient target=client;
        if (showBusy) {
            if (inFlight>12) { status("Please wait for the current request."); return; }
            status("Connecting to server…");
        }
        inFlight++;
        network.execute(() -> {
            Response response;
            try { response=target.send(command); }
            catch (IOException e) {
                response=Response.error(command,"CONNECTION","Server unavailable. Check the connection and try again.");
            }
            Response received=response;
            Platform.runLater(() -> {
                inFlight--;
                if (origin==view) {
                    if (received.success()) {
                        if (showBusy) status("");
                        onSuccess.accept(received);
                    } else if (received.code().equals("AUTH_REQUIRED") && !token.isEmpty()) {
                        signOut(); status(received.message());
                    } else {
                        if (showBusy) status(received.message());
                        onFailure.accept(received);
                    }
                }
                after.run();
            });
        });
    }

    void status(String text) { feedback.setText(text); }

    static Label label(String text,String style) {
        Label label=new Label(text);
        if (!style.isBlank()) label.getStyleClass().add(style);
        label.setWrapText(true);
        return label;
    }
    static Button button(String text,Runnable action) {
        Button button=new Button(text);
        button.setOnAction(event -> action.run());
        return button;
    }
    static Button primary(String text,Runnable action) {
        Button button=button(text,action);
        button.getStyleClass().add("primary");
        return button;
    }
    static TextField field(String placeholder) {
        var field=new TextField();
        field.setPromptText(placeholder);
        return field;
    }
    static VBox panel(Node... nodes) {
        VBox box=new VBox(12,nodes);
        box.getStyleClass().add("panel");
        return box;
    }
    static String money(String millis) {
        return String.format(Locale.ROOT,"%.3f TND",Long.parseLong(millis)/1000.0);
    }
    static String date(String epoch) {
        return Instant.ofEpochMilli(Long.parseLong(epoch)).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE dd MMM · HH:mm",Locale.ENGLISH));
    }
    static boolean confirm(String text) {
        return new Alert(Alert.AlertType.CONFIRMATION,text,ButtonType.CANCEL,ButtonType.OK)
            .showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;
    }
    @Override public void stop() {
        sessionEnded();
        if (client != null) network.execute(client::close);
        network.shutdown();
    }
}
