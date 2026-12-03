package com.cinebook.corba;

import com.sun.corba.se.impl.transport.DefaultSocketFactoryImpl;
import java.io.IOException;
import java.net.*;

public final class LocalSockets extends DefaultSocketFactoryImpl {
    @Override public ServerSocket createServerSocket(String type,InetSocketAddress address) throws IOException {
        return super.createServerSocket(type,new InetSocketAddress("127.0.0.1",address.getPort()));
    }
}
