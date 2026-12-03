package com.cinebook.server;

import java.sql.*;
import java.time.*;
import java.util.Set;
import org.h2.tools.RunScript;
import static com.cinebook.server.Database.*;

final class DemoData {
    static void initialize(Connection c) throws Exception {
        if (rows(c, "SELECT id FROM demo_seed").length != 0) return;
        try (var seed = Database.resource("/seed.sql")) { RunScript.execute(c, seed); }
        long[] rooms = new long[6];
        for (int i = 0; i < rooms.length; i++) {
            rooms[i] = Catalog.room(c, i / 2 + 1, i % 2 == 0 ? "Grand Hall" : "Studio",
                i % 2 == 0 ? 7 : 6, i % 2 == 0 ? 10 : 8, Set.of("F3","F4","F5","F6"), Set.of("A1"));
        }
        String[][] films = {
            {"Beyond the Dunes","Adventure","A cartographer follows a lost caravan route across the salt flats."},
            {"Signal at Midnight","Sci-Fi","A radio operator receives a transmission from a city that never existed."},
            {"The Last Frame","Mystery","A projectionist discovers a missing scene inside a forgotten reel."},
            {"Blue Harbor","Drama","Three siblings return to a coastal home before it disappears."},
            {"Neon Atlas","Thriller","A courier navigates a city where every street changes at sunset."},
            {"Paper Constellations","Animation","A young inventor builds a sky from discarded paper."},
            {"Under Glass","Mystery","An archivist traces a coded diary through a deserted observatory."},
            {"A Sunday in Sfax","Comedy","A family lunch becomes an elaborate contest of coincidences."},
            {"Low Tide","Drama","A marine scientist and a fisherman confront a difficult choice."},
            {"The Orchard Key","Fantasy","Two cousins discover a passage hidden beneath an olive grove."},
            {"Night Ferry","Thriller","On a crossing with no scheduled return, a passenger vanishes."},
            {"Tomorrow's Echo","Sci-Fi","A recording of tomorrow interrupts an ordinary morning."}
        };
        for (int i = 0; i < films.length; i++) {
            String[] film = films[i];
            long movie = insert(c, "INSERT INTO movies(title,synopsis,genre,minutes,release_date,rating,language,director,cast_names,poster,status) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                film[0], film[2], film[1], 94+i*2, LocalDate.now().plusDays(i<9 ? -20 : 14), "PG-13",
                i%2 == 0 ? "English" : "French", "CineBook Studio", "Fictional ensemble", "atlas:"+i, i<9 ? "SHOWING" : "SOON");
            if (i < 9) {
                for (int day = 1; day <= 7; day++) {
                    long start = LocalDate.now().plusDays(day).atTime(i < 6 ? 16 : 20, 0)
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                    insert(c, "INSERT INTO screenings(movie_id,room_id,starts,ends_at,price,format) VALUES(?,?,?,?,?,?)",
                        movie, rooms[i%6], start, start+150*60_000L, 14000+i*500, i%3==0 ? "PREMIUM" : "STANDARD");
                }
            }
        }
        user(c, "admin", "Admin", "ADMIN", "CineAdmin27!");
        user(c, "demo1", "Amira", "CUSTOMER", "CineDemo27!");
        user(c, "demo2", "Youssef", "CUSTOMER", "CineDemo27!");
        long user=Long.parseLong(rows(c,"SELECT id FROM users WHERE username='demo1'")[0][0]);
        long show=Long.parseLong(rows(c,"SELECT MAX(id) FROM screenings")[0][0]);
        String sample=Bookings.hold(c,user,java.util.UUID.randomUUID().toString(),show,Set.of("B2","B3"),300_000)[0][0];
        Bookings.pay(c,user,sample,"CINEMA",false);
        // The sample is initial history. Live events describe actions after startup.
        update(c,"DELETE FROM outbox WHERE screening=?",show);
        update(c, "INSERT INTO demo_seed VALUES(1)");
    }

    private static void user(Connection c, String username, String name, String role, String password) throws SQLException {
        update(c, "INSERT INTO users(username,email,first_name,last_name,password_hash,role) VALUES(?,?,?,?,?,?)",
            username, username+"@cinebook.invalid", name, "Demo", Passwords.hash(password), role);
    }
}
