package com.cinebook.desktop;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import javax.imageio.ImageIO;
import com.google.zxing.*;
import com.google.zxing.qrcode.QRCodeWriter;
import static com.cinebook.common.Protocol.*;

public final class CustomerApp extends DesktopApp {
    private static final String[] PALETTES={
        "#9a3f48,#2b182e","#6746a0,#19233c","#1b716b,#102b40","#315c92,#221637",
        "#925732,#412333","#74365d,#222238"
    };
    private Image artwork;
    private final List<String> announcements=new ArrayList<>();
    private LiveNotifications live;
    private Timeline timers;
    private Timeline countdown;
    private GridPane seatGrid;
    private String screeningId;
    private final Set<String> selection=new LinkedHashSet<>();
    private final Map<String,String> seatPrices=new LinkedHashMap<>();
    private Label selectionSummary;
    private Request pendingHold;
    private boolean refreshing;
    private long lastRefresh;
    private long lastSubscription;

    @Override void signedIn() {
        try {
            String current=token;
            live=new LiveNotifications(host,Integer.getInteger("cinebook.udp",5001),
                System.getProperty("cinebook.clientBroker","tcp://"+host+":61616"),
                message -> Platform.runLater(() -> {
                    if (token.equals(current)) { remember(message); status("New announcement · "+message); }
                }),
                event -> Platform.runLater(() -> {
                    if (!token.equals(current) || screeningId==null) return;
                    String[] parts=event.split("\\|");
                    if (parts.length==3 && screeningId.equals(parts[2])) refreshSeats();
                }));
        } catch (IOException e) { live=null; }
        timers=new Timeline(new KeyFrame(Duration.seconds(1),event -> {
            long now=System.currentTimeMillis();
            if (screeningId!=null && now-lastRefresh>5000) refreshSeats();
            if (live!=null && now-lastSubscription>30_000) subscribe();
        }));
        timers.setCycleCount(Animation.INDEFINITE);
        timers.play();
        home();
        if (live!=null) subscribe();
    }

    @Override void sessionEnded() {
        if (timers!=null) timers.stop();
        if (countdown!=null) countdown.stop();
        if (live!=null) live.close();
        live=null;
        announcements.clear();
        lastSubscription=0;
    }

    @Override void render(String title,String subtitle) {
        super.render(title,subtitle);
        screeningId=null;
        refreshing=false;
        if (countdown!=null) countdown.stop();
    }

    @Override void navigation(HBox bar) {
        bar.getChildren().addAll(button("Home",this::home),button("Movies",this::catalog),
            button("Screenings",() -> screenings(null)),button("My reservations",this::reservations),
            button("Notifications",this::notifications),button(username,this::profile),
            button("Settings",this::settings));
    }

    private void home() {
        render("Your Cinema Experience Starts Here","Fictional films and screenings across Sfax, Tunis and Sousse.");
        request(Operation.MOVIES,result -> {
            String[][] movies=result.rows();
            if (movies.length==0) { content.getChildren().add(label("No films available.","muted")); return; }
            String[] featured=Arrays.stream(movies).filter(movie -> movie[1].equals("Beyond the Dunes")).findFirst().orElse(movies[0]);
            VBox hero=new VBox(10,label("Featured · "+featured[2],"muted"),label(featured[1],"heading"),
                label(featured[4],""),primary("Explore film",() -> detail(featured)));
            hero.getStyleClass().add("hero");
            var feature=new StackPane();
            var backdrop=filmArt(featured[10],680,220);
            if (backdrop!=null) {
                var fade=new Region();
                fade.setStyle("-fx-background-color: linear-gradient(to right,#18111e,#18111e 37%,#18111ea0 53%,transparent 81%);");
                fade.setMouseTransparent(true);
                feature.getChildren().addAll(backdrop,fade);
                StackPane.setAlignment(backdrop,Pos.CENTER_RIGHT);
                hero.getStyleClass().add("hero-overlay");
                hero.setMinHeight(220);
                var rounded=new javafx.scene.shape.Rectangle();
                rounded.widthProperty().bind(feature.widthProperty());
                rounded.heightProperty().bind(feature.heightProperty());
                rounded.setArcWidth(30);
                rounded.setArcHeight(30);
                feature.setClip(rounded);
                feature.setStyle("-fx-background-color: #18111e;");
            }
            feature.getChildren().add(hero);
            content.getChildren().add(feature);
            section("Now showing",Arrays.stream(movies).filter(movie -> movie[11].equals("SHOWING")).limit(4).toList());
            section("Popular movies",Arrays.stream(movies).filter(movie -> movie[11].equals("SHOWING"))
                .sorted(Comparator.<String[]>comparingLong(movie -> Long.parseLong(movie[12])).reversed()).limit(4).toList());
            section("Recommended",Arrays.stream(movies).filter(movie -> movie[2].equals("Sci-Fi") || movie[2].equals("Mystery")).limit(4).toList());
            section("Coming soon",Arrays.stream(movies).filter(movie -> movie[11].equals("SOON")).toList());
            request(Operation.SCREENINGS,shows -> {
                content.getChildren().add(label("Upcoming screenings","section"));
                Arrays.stream(shows.rows()).limit(3).forEach(show -> content.getChildren().add(screeningCard(show)));
            });
        });
    }

    private void section(String name,List<String[]> films) {
        if (films.isEmpty()) return;
        FlowPane cards=new FlowPane(14,14);
        films.forEach(movie -> cards.getChildren().add(movieCard(movie)));
        content.getChildren().addAll(label(name,"section"),cards);
    }

    private void catalog() {
        render("Movie catalog","Search titles and filter the fictional CineBook program.");
        request(Operation.MOVIES,result -> {
            String[][] movies=result.rows();
            TextField search=field("Find a movie");
            var genre=new ComboBox<String>();
            genre.getItems().add("All genres");
            Arrays.stream(movies).map(movie -> movie[2]).distinct().sorted().forEach(genre.getItems()::add);
            genre.getSelectionModel().selectFirst();
            var availability=new ComboBox<>(FXCollections.observableArrayList("All statuses","Showing","Coming soon"));
            availability.getSelectionModel().selectFirst();
            var sort=new ComboBox<>(FXCollections.observableArrayList("Title","Release date","Most booked"));
            sort.getSelectionModel().selectFirst();
            FlowPane cards=new FlowPane(14,14);
            Runnable update=() -> {
                cards.getChildren().clear();
                Arrays.stream(movies)
                    .filter(movie -> movie[1].toLowerCase(Locale.ROOT).contains(search.getText().strip().toLowerCase(Locale.ROOT)))
                    .filter(movie -> genre.getValue().equals("All genres") || movie[2].equals(genre.getValue()))
                    .filter(movie -> switch(availability.getValue()) {
                        case "Showing" -> movie[11].equals("SHOWING");
                        case "Coming soon" -> movie[11].equals("SOON");
                        default -> true;
                    }).sorted(switch(sort.getValue()) {
                        case "Most booked" -> Comparator.<String[]>comparingLong(movie -> Long.parseLong(movie[12])).reversed();
                        case "Release date" -> Comparator.comparing(movie -> movie[5]);
                        default -> Comparator.comparing(movie -> movie[1]);
                    })
                    .forEach(movie -> cards.getChildren().add(movieCard(movie)));
                if (cards.getChildren().isEmpty()) cards.getChildren().add(label("No films match these filters.","muted"));
            };
            search.textProperty().addListener((o,a,b) -> update.run());
            genre.setOnAction(e -> update.run());
            availability.setOnAction(e -> update.run());
            sort.setOnAction(e -> update.run());
            content.getChildren().addAll(new FlowPane(10,10,search,genre,availability,sort),cards);
            update.run();
        });
    }

    private Node movieCard(String[] movie) {
        VBox card=panel(poster(movie),label(movie[2]+" · "+movie[3]+" min","muted"),
            button("Film details",() -> detail(movie)));
        card.setPrefWidth(215);
        return card;
    }

    private Node poster(String[] movie) {
        StackPane poster=new StackPane();
        poster.getStyleClass().add("poster");
        poster.setMinHeight(139);
        poster.setAlignment(Pos.BOTTOM_LEFT);
        String[] palette=PALETTES[Math.floorMod(movie[1].hashCode(),PALETTES.length)].split(",");
        poster.setStyle("-fx-background-color: linear-gradient(to bottom right,"+palette[0]+","+palette[1]+");");
        ImageView image=filmArt(movie[10],182,139);
        if (image!=null) {
            var fade=new Region();
            fade.setStyle("-fx-background-color: linear-gradient(to bottom,transparent 32%,#09090fdb);");
            poster.getChildren().addAll(image,fade);
            StackPane.setAlignment(image,Pos.CENTER);
        }
        var title=label(movie[1],"");
        StackPane.setMargin(title,new Insets(10));
        poster.getChildren().add(title);
        var rounded=new javafx.scene.shape.Rectangle();
        rounded.widthProperty().bind(poster.widthProperty());
        rounded.heightProperty().bind(poster.heightProperty());
        rounded.setArcWidth(18);
        rounded.setArcHeight(18);
        poster.setClip(rounded);
        return poster;
    }

    private ImageView filmArt(String reference,double width,double height) {
        ImageView view;
        if (reference.matches("atlas:(?:[0-9]|1[01])")) {
            if (artwork==null) artwork=new Image(getClass().getResource("/film-artwork.png").toExternalForm());
            int index=Integer.parseInt(reference.substring(6));
            double cellWidth=artwork.getWidth()/4,cellHeight=artwork.getHeight()/3;
            double cropHeight=Math.min(cellHeight-2,(cellWidth-2)*height/width);
            double cropWidth=Math.min(cellWidth-2,(cellHeight-2)*width/height);
            view=new ImageView(artwork);
            view.setViewport(new Rectangle2D(cellWidth*(index%4)+(cellWidth-cropWidth)/2,
                cellHeight*(index/4)+(cellHeight-cropHeight)/2,cropWidth,cropHeight));
        } else if (reference.startsWith("https://")) {
            view=new ImageView(new Image(reference,width,height,true,true,true));
            view.setPreserveRatio(true);
        } else return null;
        view.setFitWidth(width);
        view.setFitHeight(height);
        view.setSmooth(true);
        return view;
    }
    private void detail(String[] movie) {
        render(movie[1], movie[2]+" · "+movie[3]+" min · "+movie[6]+" · "+movie[7]);
        var box=panel(poster(movie),label(movie[4],""),label("Release · "+movie[5],"muted"),
            label("Director · "+movie[8],"muted"),label("Cast · "+movie[9],"muted"));
        box.setMaxWidth(620);
        ImageView artwork=filmArt(movie[10],570,235);
        if (artwork!=null) box.getChildren().set(0,artwork);
        if (movie[11].equals("SHOWING")) box.getChildren().add(primary("Find a screening",() -> screenings(movie)));
        else box.getChildren().add(label("Coming soon","section"));
        content.getChildren().add(box);
    }

    private void screenings(String[] movie) {
        render(movie==null?"Find a screening":movie[1],"Pick a cinema, date and screening format.");
        request(Operation.CINEMAS,cinemas -> request(Operation.SCREENINGS,result -> {
            var cinema=new ComboBox<String>();
            cinema.getItems().add("All cinemas");
            for (String[] row : cinemas.rows()) cinema.getItems().add(row[1]);
            cinema.getSelectionModel().selectFirst();
            var day=new DatePicker();
            day.setPromptText("Any date");
            var format=new ComboBox<>(FXCollections.observableArrayList("All formats","STANDARD","3D","PREMIUM","VIP"));
            format.getSelectionModel().selectFirst();
            VBox list=new VBox(10);
            Runnable filter=() -> {
                list.getChildren().clear();
                for (String[] show : result.rows()) {
                    if (movie!=null && !show[8].equals(movie[0])) continue;
                    if (!cinema.getValue().equals("All cinemas") && !cinema.getValue().equals(show[2])) continue;
                    if (!format.getValue().equals("All formats") && !format.getValue().equals(show[5])) continue;
                    var date=java.time.Instant.ofEpochMilli(Long.parseLong(show[4])).atZone(java.time.ZoneId.systemDefault()).toLocalDate();
                    if (day.getValue()!=null && !day.getValue().equals(date)) continue;
                    list.getChildren().add(screeningCard(show));
                }
                if (list.getChildren().isEmpty()) list.getChildren().add(label("No screenings match these filters.","muted"));
            };
            cinema.setOnAction(e -> filter.run()); day.setOnAction(e -> filter.run()); format.setOnAction(e -> filter.run());
            content.getChildren().addAll(new FlowPane(10,10,cinema,day,format,button("Clear date",() -> day.setValue(null))),list);
            filter.run();
        }));
    }

    private Node screeningCard(String[] show) {
        HBox card=new HBox(16,label(show[1],"section"),label(show[2]+" · "+show[3]+" · "+date(show[4]),""),
            label(show[5]+" · Base "+money(show[6])+" · "+show[7]+" available","muted"),
            primary("Choose seats",() -> seatMap(show)));
        card.setAlignment(Pos.CENTER_LEFT);
        return panel(card);
    }

    private void seatMap(String[] show) {
        render("Choose your seats",show[1]+" · "+show[2]+" · "+show[3]+" · "+date(show[4]));
        screeningId=show[0];
        selection.clear();
        pendingHold=null;
        seatGrid=new GridPane();
        seatGrid.setHgap(5);
        seatGrid.setVgap(5);
        seatGrid.setAlignment(Pos.CENTER);
        selectionSummary=label("Select seats to see your total.","section");
        var hall=panel(label("SCREEN","screen"),seatGrid,
            label("Green · Standard    Purple · VIP (+4.000 TND)    Cyan · Selected    Amber · Held    Red · Reserved    Gray · Unavailable","muted"),
            selectionSummary,primary("Hold selected seats",() -> hold(show)));
        hall.setAlignment(Pos.CENTER);
        content.getChildren().addAll(button("Back to screenings",() -> screenings(null)),hall);
        refreshSeats();
    }

    private void refreshSeats() {
        if (refreshing || screeningId==null) return;
        refreshing=true;
        lastRefresh=System.currentTimeMillis();
        String current=screeningId;
        request(Request.create(Operation.SEATS,token,current),result -> {
            seatGrid.getChildren().clear();
            seatPrices.clear();
            for (String[] seat : result.rows()) {
                String name=seat[0], state=seat[2];
                seatPrices.put(name,seat[3]);
                int row=name.charAt(0)-'A', column=Integer.parseInt(name.substring(1));
                if (column==1) seatGrid.add(label(name.substring(0,1),"muted"),0,row);
                var toggle=new ToggleButton(name);
                toggle.getStyleClass().addAll("seat",seat[1].toLowerCase(Locale.ROOT),state.toLowerCase(Locale.ROOT));
                toggle.setAccessibleText(name+" "+seat[1]+" "+state);
                toggle.setTooltip(new Tooltip(name+" · "+seat[1]+" · "+state+" · "+money(seat[3])));
                toggle.setDisable(!state.equals("AVAILABLE"));
                toggle.setSelected(selection.contains(name));
                // Preserve an unacknowledged hold so a connection failure can be retried with its original key.
                if (toggle.isDisabled() && pendingHold==null) {
                    selection.remove(name);
                    toggle.setSelected(false);
                }
                toggle.setOnAction(e -> {
                    pendingHold=null;
                    if (toggle.isSelected()) {
                        if (selection.size()==12) { toggle.setSelected(false); status("Select up to 12 seats."); }
                        else selection.add(name);
                    } else selection.remove(name);
                    updateSummary();
                });
                seatGrid.add(toggle,column,row);
            }
            updateSummary();
        },() -> { if (current.equals(screeningId)) refreshing=false; },seatGrid.getChildren().isEmpty());
    }

    private void updateSummary() {
        if (selection.isEmpty()) { selectionSummary.setText("Select seats to see your total."); return; }
        int total=selection.stream().mapToInt(seat -> Integer.parseInt(seatPrices.getOrDefault(seat,"0"))).sum();
        String items=String.join(" · ",selection.stream().map(seat -> seat+" "+money(seatPrices.getOrDefault(seat,"0"))).toList());
        selectionSummary.setText(selection.size()+" ticket(s)  ·  "+items+"  ·  Total "+money(Integer.toString(total)));
    }

    private void hold(String[] show) {
        if (selection.isEmpty()) { status("Select at least one available seat."); return; }
        if (pendingHold==null) pendingHold=Request.create(Operation.HOLD,token,show[0],String.join(",",selection));
        Request command=pendingHold;
        request(command,result -> {
            pendingHold=null;
            String[] booking=result.rows()[0];
            if (booking[1].equals("PENDING")) checkout(booking);
            else { reservations(); status("Reservation status · "+booking[1]); }
        },error -> { if (!error.code().equals("CONNECTION")) { pendingHold=null; refreshSeats(); } },() -> {},true);
    }

    private void checkout(String[] booking) {
        render("Review and pay",booking[2]+" · "+booking[3]+" · "+booking[4]+" · "+date(booking[5]));
        Label remaining=label("","muted");
        var method=new ComboBox<>(FXCollections.observableArrayList("CARD","CINEMA","WALLET"));
        method.getSelectionModel().selectFirst();
        var fail=new CheckBox("Simulate payment failure");
        Button pay=primary("Confirm simulated payment",() -> request(Operation.PAY,result -> {
            if (result.rows()[0][0].equals("PAID")) confirmation(booking);
            else { reservations(); status("Simulated payment failed. The seats were released."); }
        },booking[0],method.getValue(),fail.isSelected()?"FAIL":"SUCCESS"));
        var box=panel(label("Seats · "+booking[6],"section"),label("Total · "+money(booking[7]),"section"),
            remaining,label("Payment method · No real payment details are collected.","muted"),method,fail,pay,
            button("Release hold",() -> request(Operation.RELEASE,r -> reservations(),booking[0])));
        box.setMaxWidth(640);
        content.getChildren().add(box);
        Runnable tick=() -> {
            long seconds=Math.max(0,(Long.parseLong(booking[8])-System.currentTimeMillis()+999)/1000);
            remaining.setText(seconds==0?"Hold expired. You can return to My reservations.":String.format("Hold expires in %d:%02d",seconds/60,seconds%60));
            // Pay stays available after the timer so a lost response can be recovered idempotently.
        };
        countdown=new Timeline(new KeyFrame(Duration.seconds(1),event -> tick.run()));
        countdown.setCycleCount(Animation.INDEFINITE);
        tick.run();
        countdown.play();
    }

    private void confirmation(String[] booking) {
        render("Booking confirmed",booking[2]+" · "+booking[6]);
        content.getChildren().add(panel(label("Reservation · "+booking[0],"section"),
            label("Simulated payment accepted · "+money(booking[7]),"muted"),
            primary("View digital tickets",() -> tickets(booking[0]))));
    }

    private void reservations() {
        render("My reservations","Review upcoming screenings, past bookings and cancellations.");
        request(Operation.RESERVATIONS,result -> {
            if (result.rows().length==0) content.getChildren().add(label("You have no reservations yet.","muted"));
            for (String[] row : result.rows()) {
                var box=panel(label(row[2]+" · "+row[1],"section"),
                    label(row[3]+" · "+row[4]+" · "+date(row[5])+" · Seats "+row[6]+" · "+money(row[7]),"muted"),
                    label(row[0],"muted"));
                HBox buttons=new HBox(8);
                if (row[1].equals("CONFIRMED")) buttons.getChildren().add(primary("View tickets",() -> tickets(row[0])));
                if (row[1].equals("PENDING")) buttons.getChildren().add(primary("Resume payment",() -> checkout(row)));
                if ((row[1].equals("PENDING") || row[1].equals("CONFIRMED")) && Long.parseLong(row[5])>System.currentTimeMillis())
                    buttons.getChildren().add(button("Cancel booking",() -> {
                        if (confirm("Cancel this reservation and release its seats?")) request(Operation.CANCEL,r -> reservations(),row[0]);
                    }));
                box.getChildren().add(buttons);
                content.getChildren().add(box);
            }
        });
    }

    private void tickets(String reference) {
        render("Digital tickets","Present the QR code at the cinema entrance.");
        request(Operation.TICKETS,result -> {
            if (result.rows().length==0) content.getChildren().add(label("No active tickets for this reservation.","muted"));
            for (String[] row : result.rows()) {
                try {
                    var matrix=new QRCodeWriter().encode(row[0],BarcodeFormat.QR_CODE,192,192);
                    var visual=new WritableImage(192,192);
                    var png=new BufferedImage(192,192,BufferedImage.TYPE_INT_RGB);
                    for (int y=0;y<192;y++) for (int x=0;x<192;x++) {
                        int color=matrix.get(x,y)?0xff09090f:0xffffffff;
                        visual.getPixelWriter().setArgb(x,y,color);
                        png.setRGB(x,y,color);
                    }
                    var details=panel(label("CINEBOOK","brand"),label(row[1],"section"),
                        label(row[2]+" · "+row[3]+" · "+date(row[4]),"muted"),
                        label("Seat "+row[5]+" · "+row[6]+" · "+money(row[7]),""),
                        label("Reservation · "+row[8],"muted"),label("Ticket · "+row[0],"muted"),
                        button("Save QR as PNG",() -> saveQr(row[0],png)));
                    HBox ticket=new HBox(16,new ImageView(visual),details);
                    ImageView film=filmArt(row[10],160,195);
                    if (film!=null) ticket.getChildren().add(1,film);
                    ticket.setAlignment(Pos.CENTER_LEFT);
                    var export=button("Save ticket as PNG",() -> saveTicket(row[0],ticket));
                    content.getChildren().addAll(ticket,export);

                } catch (WriterException e) { status("Could not encode this ticket."); }
            }
        },reference);
    }

    private void saveTicket(String code,HBox ticket) {
        WritableImage visual=ticket.snapshot(null,null);
        int width=(int)visual.getWidth(),height=(int)visual.getHeight();
        int[] pixels=new int[width*height];
        visual.getPixelReader().getPixels(0,0,width,height,PixelFormat.getIntArgbInstance(),pixels,0,width);
        var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,width,height,pixels,0,width);
        savePng("CineBook-ticket-"+code+".png",image);
    }

    private void saveQr(String code,BufferedImage image) {
        savePng("CineBook-QR-"+code+".png",image);
    }

    private void savePng(String name,BufferedImage image) {
        var chooser=new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG image","*.png"));
        chooser.setInitialFileName(name);
        var destination=chooser.showSaveDialog(stage);
        if (destination==null) return;
        try { ImageIO.write(image,"PNG",destination); status("PNG saved."); }
        catch (IOException e) { status("Could not save the PNG."); }
    }

    private void notifications() {
        render("Notifications","Cinema announcements are broadcast over UDP and saved on the server.");
        if (live==null) { content.getChildren().add(label("Live announcements are unavailable.","muted")); return; }
        request(Operation.UDP_SUBSCRIBE,result -> {
            Set<String> messages=new LinkedHashSet<>(announcements);
            for (String[] row : result.rows()) messages.add(row[0]);
            if (messages.isEmpty()) content.getChildren().add(label("No announcements yet.","muted"));
            messages.forEach(message -> content.getChildren().add(panel(label(message,""))));
        },Integer.toString(live.udpPort()));
    }

    private void subscribe() {
        if (live==null) return;
        lastSubscription=System.currentTimeMillis();
        request(Request.create(Operation.UDP_SUBSCRIBE,token,Integer.toString(live.udpPort())),r -> {},() -> {},false);
    }

    private void remember(String message) {
        announcements.remove(message);
        announcements.addFirst(message);
        if (announcements.size()>25) announcements.removeLast();
    }
}
