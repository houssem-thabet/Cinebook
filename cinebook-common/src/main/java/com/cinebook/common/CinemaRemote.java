package com.cinebook.common;

import java.rmi.Remote;
import java.rmi.RemoteException;
import static com.cinebook.common.Protocol.*;

public interface CinemaRemote extends Remote {
    Response catalog() throws RemoteException;
    Response quote(String token, String screening, String seats) throws RemoteException;
    Response statistics(String token) throws RemoteException;
}
