package com.cinebook.server;

import com.cinebook.common.CinemaRemote;
import java.net.*;
import java.rmi.*;
import java.rmi.registry.*;
import java.rmi.server.RMIServerSocketFactory;
import java.rmi.server.UnicastRemoteObject;
import java.util.Hashtable;
import javax.naming.*;
import static com.cinebook.common.Protocol.*;

final class RemoteDirectory implements AutoCloseable {
    private final Registry registry;
    private final CinemaRemote implementation;
    private final int port;

    RemoteDirectory(InetAddress bind, String advertisedHost, int port, CinemaService service) throws Exception {
        this.port = port;
        System.setProperty("java.rmi.server.hostname", advertisedHost);
        RMIServerSocketFactory bindFactory = value -> new ServerSocket(value, 50, bind);
        registry = LocateRegistry.createRegistry(port, null, bindFactory);
        implementation = new CinemaRemote() {
            @Override public Response catalog() {
                return service.handle(Request.create(Operation.MOVIES,""),null);
            }
            @Override public Response quote(String token,String screening,String seats) {
                return service.handle(Request.create(Operation.QUOTE,token,screening,seats),null);
            }
            @Override public Response statistics(String token) {
                return service.handle(Request.create(Operation.STATS,token),null);
            }
        };
        try {
            var stub = UnicastRemoteObject.exportObject(implementation, 0, null, bindFactory,
                info -> info.depth()>3 || info.references()>16 || info.arrayLength()>=0
                    ? java.io.ObjectInputFilter.Status.REJECTED : java.io.ObjectInputFilter.Status.UNDECIDED);
            String localHost=bind.isAnyLocalAddress()?"127.0.0.1":bind.getHostAddress();
            Context context=directory(localHost,port);
            try { context.rebind("CineBook",stub); }
            finally { context.close(); }
        } catch (Exception e) {
            close();
            throw e;
        }
    }

    static CinemaRemote lookup(String host, int port) throws NamingException {
        Context context=directory(host,port);
        try { return (CinemaRemote) context.lookup("CineBook"); }
        finally { context.close(); }
    }

    private static Context directory(String host,int port) throws NamingException {
        var environment = new Hashtable<String,String>();
        if (host.contains(":") && !host.startsWith("[")) host="["+host+"]";
        environment.put(Context.INITIAL_CONTEXT_FACTORY,"com.sun.jndi.rmi.registry.RegistryContextFactory");
        environment.put(Context.PROVIDER_URL,"rmi://"+host+":"+port);
        return new InitialContext(environment);
    }

    int port() { return port; }

    @Override public void close() {
        try { UnicastRemoteObject.unexportObject(implementation,true); } catch (NoSuchObjectException ignored) {}
        try { UnicastRemoteObject.unexportObject(registry,true); } catch (NoSuchObjectException ignored) {}
    }
}
