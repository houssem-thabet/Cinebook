package com.cinebook.desktop;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javafx.util.Duration;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;

public final class DesktopSmoke {
    private static final CompletableFuture<Void> finished=new CompletableFuture<>();
    private final boolean admin;
    private final boolean observer;
    private final Path output;
    private DesktopApp app;

    private DesktopSmoke(String role,Path output) {
        this.admin=role.equals("admin");
        this.observer=role.equals("observer");
        this.output=output;
    }

    public static void main(String[] args) throws Exception {
        var run=new DesktopSmoke(args[0],Path.of(args[1]));
        Files.createDirectories(run.output);
        Platform.startup(run::start);
        try { finished.get(60,TimeUnit.SECONDS); }
        finally { Platform.exit(); }
    }

    private void start() {
        guarded(() -> {
            app=admin?new AdminApp():new CustomerApp();
            app.start(new Stage());
            if (!admin && !observer) capture("splash");
            await(() -> has("Sign in"),this::signIn);
        });
    }

    private void signIn() throws Exception {
        capture(admin?"admin-login":"customer-login");
        fields().getFirst().setText(admin?"admin":observer?"demo2":"demo1");
        ((PasswordField)node(n -> n instanceof PasswordField)).setText(admin?"CineAdmin27!":"CineDemo27!");
        click("Sign in");
        if (admin) await(() -> has("Open analytics"),this::adminFlow);
        else await(() -> has("Explore film") && app.feedback.getText().isEmpty(),observer?this::observerFlow:this::customerFlow);
    }

    private void customerFlow() throws Exception {
        capture("customer-home");
        click("Movies");
        await(() -> has("Film details"),() -> {
            capture("movie-catalog");
            click("Home");
            await(() -> has("Explore film"),() -> {
                click("Explore film");
                capture("movie-details");
                openSeats(() -> {
                    seat().fire();
                    capture("seat-selection");
                    click("Hold selected seats");
                    await(() -> has("Confirm simulated payment"),() -> {
                        capture("payment");
                        click("Confirm simulated payment");
                        await(() -> has("View digital tickets"),() -> {
                            capture("booking-confirmation");
                            click("View digital tickets");
                            await(() -> has("Save QR as PNG"),() -> {
                                verifyQr();
                                capture("digital-ticket");
                                done();
                            });
                        });
                    });
                });
            });
        });
    }

    private void observerFlow() throws Exception {
        click("Explore film");
        openSeats(() -> {
            if (seat().isDisabled()) throw new AssertionError("Observer seat is already unavailable");
            System.out.println("Observer ready");
            waitUntil(() -> seat()!=null && seat().getStyleClass().contains("reserved"),() -> {
                capture("customer-live-availability");
                waitUntil(() -> app.feedback.getText().startsWith("New announcement"),() -> {
                    click("Notifications");
                    await(() -> node(n -> n instanceof Label label && label.getText().equals("CineBook demo screening tonight"))!=null,() -> {
                        capture("customer-udp-announcement");
                        done();
                    });
                },System.nanoTime()+TimeUnit.SECONDS.toNanos(25));
            },System.nanoTime()+TimeUnit.SECONDS.toNanos(25));
        });
    }

    private void openSeats(Task next) {
        click("Find a screening");
        await(() -> has("Choose seats"),() -> {
            if (!observer) capture("screening-selection");
            click("Choose seats");
            await(() -> seat()!=null,next);
        });
    }

    private ToggleButton seat() {
        return (ToggleButton)node(n -> n instanceof ToggleButton b && b.getText().equals("C5"));
    }

    private void adminFlow() throws Exception {
        capture("admin-dashboard");
        click("Open analytics");
        await(() -> node(n -> n instanceof javafx.scene.chart.PieChart)!=null,() -> {
            capture("admin-analytics");
            click("Movies");
            await(() -> has("Add movie"),() -> {
                capture("movie-management");
                var menu=(MenuButton)node(n -> n instanceof MenuButton b && b.getText().equals("Management"));
                menu.getItems().stream().filter(item -> item.getText().equals("Server monitor")).findFirst().orElseThrow().fire();
                await(() -> has("Refresh"),() -> {
                    capture("server-monitor");
                    menu("Announcements");
                    var text=(TextArea)node(n -> n instanceof TextArea);
                    text.setText("CineBook demo screening tonight");
                    var dialogTimer=new PauseTransition(Duration.millis(300));
                    dialogTimer.setOnFinished(e -> javafx.stage.Window.getWindows().stream().filter(window -> window.isShowing()
                        && window.getScene().getRoot() instanceof DialogPane).findFirst().ifPresent(window -> {
                        var dialog=(DialogPane)window.getScene().getRoot();
                        ((Button)dialog.lookupButton(ButtonType.OK)).fire();
                    }));
                    dialogTimer.play();
                    click("Publish announcement");
                    await(() -> app.feedback.getText().equals("Announcement published."),() -> {
                        capture("admin-announcements");
                        done();
                    });
                });
            });
        });
    }

    private void menu(String caption) {
        var menu=(MenuButton)node(n -> n instanceof MenuButton b && b.getText().equals("Management"));
        menu.getItems().stream().filter(item -> item.getText().equals(caption)).findFirst().orElseThrow().fire();
    }

    private void verifyQr() throws Exception {
        var view=(javafx.scene.image.ImageView)node(n -> n instanceof javafx.scene.image.ImageView image
            && image.getImage().getWidth()==192 && image.getImage().getHeight()==192);
        if (view==null) throw new AssertionError("Missing QR code");
        int[] pixels=new int[192*192];
        view.getImage().getPixelReader().getPixels(0,0,192,192,javafx.scene.image.PixelFormat.getIntArgbInstance(),pixels,0,192);
        var source=new com.google.zxing.RGBLuminanceSource(192,192,pixels);
        var bitmap=new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(source));
        String ticket=new com.google.zxing.MultiFormatReader().decode(bitmap).getText();
        java.util.UUID.fromString(ticket);
        if (node(n -> n instanceof Label label && label.getText().equals("Ticket · "+ticket))==null)
            throw new AssertionError("Decoded QR ID does not match the displayed ticket");
        System.out.println("Decoded QR matches the displayed ticket ID");
    }

    private void capture(String name) throws Exception {
        WritableImage image=app.stage.getScene().snapshot(null);
        int width=(int)image.getWidth(),height=(int)image.getHeight();
        int[] pixels=new int[width*height];
        image.getPixelReader().getPixels(0,0,width,height,javafx.scene.image.PixelFormat.getIntArgbInstance(),pixels,0,width);
        var out=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0,0,width,height,pixels,0,width);
        ImageIO.write(out,"PNG",output.resolve(name+".png").toFile());
        System.out.println("Captured "+name);
    }

    private java.util.List<TextField> fields() {
        return app.frame.lookupAll(".text-field").stream().filter(n -> n instanceof TextField && !(n instanceof PasswordField))
            .map(TextField.class::cast).toList();
    }

    private Node node(java.util.function.Predicate<Node> condition) {
        app.frame.applyCss();
        app.frame.layout();
        return app.frame.lookupAll("*").stream().filter(condition).findFirst().orElse(null);
    }
    private boolean has(String caption) { return node(n -> n instanceof Button b && b.getText().equals(caption))!=null; }
    private void click(String caption) {
        var button=(Button)node(n -> n instanceof Button b && b.getText().equals(caption));
        if (button==null) throw new AssertionError("Missing button: "+caption);
        button.fire();
    }
    private void done() {
        app.stop();
        app.stage.close();
        finished.complete(null);
    }

    private void await(BooleanSupplier condition,Task next) {
        waitUntil(condition,next,System.nanoTime()+TimeUnit.SECONDS.toNanos(8));
    }
    private void waitUntil(BooleanSupplier condition,Task next,long deadline) {
        guarded(() -> {
            if (condition.getAsBoolean()) { next.run(); return; }
            if (System.nanoTime()>=deadline) throw new AssertionError("UI timed out: "+app.feedback.getText());
            var timer=new PauseTransition(Duration.millis(150));
            timer.setOnFinished(e -> Platform.runLater(() -> waitUntil(condition,next,deadline)));
            timer.play();
        });
    }
    private void guarded(Task task) {
        try { task.run(); } catch (Throwable e) {
            if (app!=null) app.stop();
            finished.completeExceptionally(e);
        }
    }
    interface Task { void run() throws Exception; }
}
