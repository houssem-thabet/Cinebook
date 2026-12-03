package com.cinebook.desktop;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.chart.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import static com.cinebook.common.Protocol.*;

public final class AdminApp extends DesktopApp {
    private record Column(String name,int index) {}
    private record Field(String name,String initial) {}
    private final Map<String,Runnable> sections=new LinkedHashMap<>();

    public AdminApp() {
        admin=true;
        sections.put("Dashboard",this::dashboard);
        sections.put("Movies",this::movies);
        sections.put("Cinemas",this::cinemas);
        sections.put("Rooms",this::rooms);
        sections.put("Screenings",this::screenings);
        sections.put("Reservations",() -> reservations(null));
        sections.put("Customers",this::customers);
        sections.put("Verify ticket",this::verification);
        sections.put("Analytics",this::analytics);
        sections.put("Announcements",this::announcements);
        sections.put("Server monitor",this::monitor);
        sections.put("Settings",this::settings);
    }

    @Override void signedIn() { dashboard(); }

    @Override void navigation(HBox bar) {
        bar.getChildren().addAll(button("Dashboard",this::dashboard),button("Movies",this::movies),
            button("Screenings",this::screenings),button("Reservations",() -> reservations(null)));
        var menu=new MenuButton("Management");
        sections.forEach((name,action) -> {
            var item=new MenuItem(name);
            item.setOnAction(e -> action.run());
            menu.getItems().add(item);
        });
        bar.getChildren().addAll(menu,button(username,this::profile));
    }

    private void dashboard() {
        render("Operations dashboard","Live totals from the central reservation database.");
        request(Operation.STATS,result -> {
            FlowPane cards=new FlowPane(12,12);
            Set<String> metrics=Set.of("Movies","Cinemas","Screenings","Users","Reservations","Confirmed",
                "Cancelled","Tickets sold","Simulated revenue (millimes)","Connected clients","Active holds","Seat conflicts","Average occupancy");
            for (String[] metric : result.rows()) {
                if (!metrics.contains(metric[0])) continue;
                boolean revenue=metric[0].equals("Simulated revenue (millimes)");
                VBox card=panel(label(revenue?"Simulated revenue":metric[0],"muted"),
                    label(revenue?money(metric[1]):metric[1],"heading"));
                card.setPrefWidth(225);
                cards.getChildren().add(card);
            }
            content.getChildren().addAll(cards,new HBox(12,primary("Open analytics",this::analytics),
                button("Server monitor",this::monitor),button("Refresh dashboard",this::dashboard)));
        });
    }

    private void analytics() {
        render("Booking analytics","Confirmed bookings, revenue and reservation status from H2.");
        request(Operation.ANALYTICS,result -> {
            if (result.rows().length==0) {
                content.getChildren().add(label("Analytics appear after the first reservation.","muted"));
                return;
            }
            var status=new PieChart();
            status.setTitle("Reservation status");
            status.setPrefHeight(280);
            for (String[] row : result.rows()) if (row[0].equals("Status"))
                status.getData().add(new PieChart.Data(row[1],Double.parseDouble(row[2])));
            content.getChildren().add(status);
            for (String group : List.of("Film","Daily bookings","Daily revenue","Occupancy")) {
                var chart=new BarChart<String,Number>(new CategoryAxis(),new NumberAxis());
                chart.setTitle(group.equals("Film")?"Confirmed bookings by film":group+(group.equals("Daily revenue")?" (TND)":group.equals("Occupancy")?" by screening (%)":""));
                chart.setLegendVisible(false);
                chart.setPrefHeight(290);
                var values=new XYChart.Series<String,Number>();
                Arrays.stream(result.rows()).filter(row -> row[0].equals(group)).sorted(Comparator.comparing(row -> row[1]))
                    .forEach(row -> values.getData().add(new XYChart.Data<>(row[1],
                        Double.parseDouble(row[2])/(group.equals("Daily revenue")?1000:1))));
                if (!values.getData().isEmpty()) {
                    chart.getData().add(values);
                    content.getChildren().add(chart);
                }
            }
        });
    }

    private void movies() {
        render("Movies","Publish, edit and archive films in the customer catalog.");
        request(Operation.MOVIES,result -> {
            TableView<String[]> table=table(result.rows(),new Column("ID",0),new Column("Title",1),
                new Column("Genre",2),new Column("Minutes",3),new Column("Release",5),new Column("Status",11));
            content.getChildren().addAll(new HBox(8,primary("Add movie",() -> editMovie(null)),
                button("Edit selected",() -> selected(table,this::editMovie)),
                button("Archive selected",() -> selected(table,row -> {
                    if (confirm("Archive "+row[1]+"?")) request(Operation.ARCHIVE_MOVIE,r -> movies(),row[0]);
                }))),searchable(table,result.rows()));
        });
    }

    private void editMovie(String[] values) {
        String[] empty={"","","","100","",LocalDate.now().toString(),"PG-13","English","","","","SHOWING"};
        String[] row=values==null?empty:values;
        form(values==null?"Add movie":"Edit movie","Poster URL is optional. Status values are SHOWING, SOON and ARCHIVED.",
            answers -> request(Operation.SAVE_MOVIE,r -> movies(),withId(row[0],answers)),
            () -> movies(),fields(row,1,"Title","Genre","Duration (minutes)","Synopsis","Release date (YYYY-MM-DD)",
                "Age classification","Language","Director","Cast","Poster URL (HTTPS)","Status"));
    }

    private void cinemas() {
        render("Cinemas","Manage the venues displayed in the customer application.");
        request(Operation.CINEMAS,result -> {
            TableView<String[]> list=table(result.rows(),new Column("ID",0),new Column("Cinema",1),new Column("City",2));
            content.getChildren().addAll(new HBox(8,primary("Add cinema",() -> editCinema(new String[]{"","",""})),
                button("Edit selected",() -> selected(list,this::editCinema))),searchable(list,result.rows()));
        });
    }

    private void editCinema(String[] row) {
        form(row[0].isEmpty()?"Add cinema":"Edit cinema","Cinema names and locations appear on tickets.",
            values -> request(Operation.SAVE_CINEMA,r -> cinemas(),withId(row[0],values)),this::cinemas,
            new Field("Cinema name",row[1]),new Field("City",row[2]));
    }

    private void rooms() {
        render("Rooms and seats","Create rooms and edit seating layouts before scheduling their first screening.");
        request(Operation.ROOMS,result -> {
            TableView<String[]> list=table(result.rows(),new Column("ID",0),new Column("Cinema",1),
                new Column("Room",2),new Column("Rows",3),new Column("Columns",4),
                new Column("VIP seats",6),new Column("Unavailable",7));
            content.getChildren().addAll(new HBox(8,primary("Add room",() -> editRoom(null)),
                button("Edit selected",() -> selected(list,this::editRoom))),searchable(list,result.rows()));
        });
    }

    private void editRoom(String[] row) {
        String[] values=row==null?new String[]{"","","7","10","F3,F4,F5","A1"}:
            new String[]{row[5],row[2],row[3],row[4],row[6],row[7]};
        form(row==null?"Add room":"Edit room",
            "Use a valid cinema ID and comma-separated seat labels.",
            answers -> {
                if (row==null) request(Operation.ADD_ROOM,r -> rooms(),answers);
                else request(Operation.UPDATE_ROOM,r -> rooms(),withId(row[0],answers));
            },this::rooms,fields(values,0,"Cinema ID","Room name","Rows (1–16)","Columns (1–20)","VIP seats","Unavailable seats"));
    }
    private void screenings() {
        render("Screenings","Schedule screenings, view occupancy and cancel upcoming sessions.");
        request(Operation.SCREENINGS,result -> {
            String[][] visible=Arrays.stream(result.rows()).map(raw -> {
                String[] row=raw.clone();
                row[4]=date(raw[4]);
                row[6]=money(raw[6]);
                return row;
            }).toArray(String[][]::new);
            TableView<String[]> list=table(visible,new Column("ID",0),new Column("Film",1),new Column("Cinema",2),
                new Column("Room",3),new Column("Starts",4),new Column("Format",5),
                new Column("Base price",6),new Column("Available",7),new Column("Cancelled",11));
            content.getChildren().addAll(new HBox(8,primary("Add screening",() -> editScreening(null)),
                button("Edit selected",() -> selected(list,row -> Arrays.stream(result.rows()).filter(raw -> raw[0].equals(row[0]))
                    .findFirst().ifPresent(this::editScreening))),
                button("Cancel selected",() -> selected(list,row -> {
                    if (confirm("Cancel this screening and its active bookings?")) request(Operation.CANCEL_SCREENING,r -> screenings(),row[0]);
                }))),searchable(list,visible));
        });
    }

    private void editScreening(String[] row) {
        String[] data=row==null?new String[]{"","","",
            LocalDateTime.now().plusDays(1).withSecond(0).withNano(0).toString(),"15000","STANDARD"}:
            new String[]{row[0],row[8],row[10],LocalDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(row[4])),
                ZoneId.systemDefault()).toString(),row[6],row[5]};
        form(data[0].isBlank()?"Add screening":"Edit screening",
            "Use movie and room IDs from the management tables. Formats are STANDARD, 3D, PREMIUM and VIP.",
            values -> {
                try {
                    values[2]=Long.toString(LocalDateTime.parse(values[2]).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
                    request(Operation.SAVE_SCREENING,r -> screenings(),withId(data[0],values));
                } catch (DateTimeException e) { status("Enter a local date and time such as 2026-12-14T19:30."); }
            },this::screenings,fields(data,1,"Movie ID","Room ID","Starts (YYYY-MM-DDTHH:mm)","Base price (millimes)","Format"));
    }

    private void reservations(String[] customer) {
        render(customer==null?"Reservations":"Bookings for "+customer[1],"Search by reference, status, film or seat.");
        request(Operation.RESERVATIONS,result -> {
            String[][] data=Arrays.stream(result.rows()).map(raw -> {
                String[] row=raw.clone(); row[5]=date(raw[5]); row[7]=money(raw[7]); return row;
            }).toArray(String[][]::new);
            var list=table(data,new Column("Reference",0),new Column("Status",1),new Column("Film",2),
                new Column("Cinema",3),new Column("Date",5),new Column("Seats",6),new Column("Total",7),new Column("Customer ID",9));
            content.getChildren().addAll(new HBox(8,button("Open tickets",() -> selected(list,row ->
                request(Operation.TICKETS,r -> {
                    if (r.rows().length==0) { status("No active tickets for this booking."); return; }
                    render("Tickets for "+row[2],row[0]);
                    content.getChildren().add(table(r.rows(),new Column("Ticket code",0),new Column("Seat",5),new Column("Used",9)));
                },row[0]))),
                button("Cancel selected",() -> selected(list,row -> {
                    if (confirm("Cancel reservation "+row[0]+"?")) request(Operation.CANCEL,r -> reservations(customer),row[0]);
                }))),searchable(list,data));
        },customer==null?new String[0]:new String[]{customer[0]});
    }

    private void customers() {
        render("Customers","Search accounts, view booking history and control access.");
        request(Operation.CUSTOMERS,result -> {
            var list=table(result.rows(),new Column("ID",0),new Column("Username",1),new Column("Email",2),
                new Column("First name",3),new Column("Last name",4),new Column("Active",5));
            content.getChildren().addAll(new HBox(8,button("Booking history",() -> selected(list,this::reservations)),
                button("Toggle account access",() -> selected(list,row -> {
                    boolean activate=!Boolean.parseBoolean(row[5]);
                    if (confirm((activate?"Activate ":"Deactivate ")+row[1]+"?")) request(Operation.SET_ACTIVE,r -> customers(),
                        row[0],Boolean.toString(activate));
                }))),searchable(list,result.rows()));
        });
    }

    private void verification() {
        render("Ticket verification","Enter the opaque ticket ID from a scan or the customer ticket.");
        TextField code=field("Ticket reference");
        VBox box=panel(code,primary("Validate and admit",() -> {
            if (confirm("Validate this ticket and mark it as used?")) request(Operation.VERIFY,r -> {
                status("Ticket accepted. Admission recorded.");
                code.clear();
            },code.getText().trim());
        }));
        box.setMaxWidth(610);
        content.getChildren().add(box);
    }

    private void announcements() {
        render("Announcements","Send a message to customers connected over UDP.");
        TextArea message=new TextArea();
        message.setPromptText("Enter the cinema announcement");
        message.setWrapText(true);
        message.setPrefRowCount(4);
        var box=panel(message,primary("Publish announcement",() -> {
            if (confirm("Publish this announcement to customers?")) request(Operation.ANNOUNCE,r -> {
                status("Announcement published."); message.clear();
            },message.getText());
        }));
        box.setMaxWidth(680);
        content.getChildren().add(box);
    }

    private void monitor() {
        render("Server monitor","Service status, connection counts and reservation conflicts.");
        request(Operation.STATS,result -> {
            String[][] metrics=Arrays.stream(result.rows()).filter(row -> !row[0].startsWith("Log ")).toArray(String[][]::new);
            String[][] log=Arrays.stream(result.rows()).filter(row -> row[0].startsWith("Log "))
                .map(row -> new String[]{row[0].substring(4),row[1]}).toArray(String[][]::new);
            content.getChildren().addAll(button("Refresh",this::monitor),
                table(metrics,new Column("Metric",0),new Column("Value",1)),
                label("Recent server activity","section"),table(log,new Column("UTC",0),new Column("Event",1)));
        });
    }

    private void form(String title,String instructions,Consumer<String[]> submit,Runnable back,Field... fields) {
        render(title,instructions);
        GridPane grid=new GridPane();
        grid.setHgap(14); grid.setVgap(10); grid.setPadding(new Insets(4));
        TextField[] inputs=new TextField[fields.length];
        for (int i=0;i<fields.length;i++) {
            Label name=label(fields[i].name(),"muted");
            inputs[i]=field(fields[i].name());
            inputs[i].setText(fields[i].initial());
            name.setLabelFor(inputs[i]);
            grid.addRow(i,name,inputs[i]);
            GridPane.setHgrow(inputs[i],Priority.ALWAYS);
        }
        var box=panel(grid,new HBox(10,primary("Save",() -> submit.accept(Arrays.stream(inputs).map(TextField::getText)
            .toArray(String[]::new))),button("Back",back)));
        box.setMaxWidth(700);
        content.getChildren().add(box);
    }

    private static Field[] fields(String[] row,int offset,String... names) {
        Field[] fields=new Field[names.length];
        for (int i=0;i<names.length;i++) fields[i]=new Field(names[i],row[i+offset]);
        return fields;
    }

    private static String[] withId(String id,String[] values) {
        String[] full=new String[values.length+1];
        full[0]=id;
        System.arraycopy(values,0,full,1,values.length);
        return full;
    }

    private void selected(TableView<String[]> table, Consumer<String[]> action) {
        String[] row=table.getSelectionModel().getSelectedItem();
        if (row==null) status("Select a row first."); else action.accept(row);
    }

    private static Node searchable(TableView<String[]> table,String[][] all) {
        TextField filter=field("Search table");
        filter.textProperty().addListener((o,a,b) -> {
            String needle=b.strip().toLowerCase(Locale.ROOT);
            table.setItems(FXCollections.observableArrayList(Arrays.stream(all)
                .filter(row -> String.join(" ",row).toLowerCase(Locale.ROOT).contains(needle)).toList()));
        });
        return new VBox(10,filter,table);
    }

    private static TableView<String[]> table(String[][] data,Column... columns) {
        TableView<String[]> table=new TableView<>(FXCollections.observableArrayList(data));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(label("No matching records.","muted"));
        table.setPrefHeight(440);
        for (Column column : columns) {
            var heading=new TableColumn<String[],String>(column.name());
            heading.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue()[column.index()]));
            table.getColumns().add(heading);
        }
        return table;
    }
}
