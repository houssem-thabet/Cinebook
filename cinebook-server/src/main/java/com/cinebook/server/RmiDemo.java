package com.cinebook.server;

public final class RmiDemo {
    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 1099;
        var result = RemoteDirectory.lookup(host,port).catalog();
        if (!result.success()) throw new IllegalStateException(result.message());
        for (String[] row : result.rows()) System.out.println(row[0] + "  " + row[1] + "  " + row[2]);
    }
}
