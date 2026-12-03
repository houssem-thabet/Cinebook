package com.cinebook.corba;

import cinebookPricing.*;
import com.cinebook.common.Pricing;
import com.sun.corba.se.impl.naming.cosnaming.TransientNameService;
import java.util.Properties;
import org.omg.CORBA.ORB;
import org.omg.CosNaming.*;
import org.omg.PortableServer.*;

public final class PricingServer {
    public static void main(String[] args) throws Exception {
        String port=args.length==0?"900":args[0];
        Properties config=new Properties();
        config.setProperty("org.omg.CORBA.ORBInitialHost","127.0.0.1");
        config.setProperty("org.omg.CORBA.ORBInitialPort",port);
        config.setProperty("com.sun.CORBA.ORBServerHost","127.0.0.1");
        config.setProperty("com.sun.CORBA.POA.ORBPersistentServerPort",port);
        config.setProperty("com.sun.CORBA.transport.ORBSocketFactoryClass",LocalSockets.class.getName());
        ORB orb=ORB.init(new String[0],config);
        registerPricing(orb);
        System.out.println("CineBook CORBA CinemaPricing ready on loopback port "+port);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> orb.shutdown(false)));
        orb.run();
    }

    private static void registerPricing(ORB orb) throws Exception {
        TransientNameService names=new TransientNameService((com.sun.corba.se.spi.orb.ORB)orb);
        org.omg.CORBA.Object contextRef=names.initialNamingContext();
        POA root=POAHelper.narrow(orb.resolve_initial_references("RootPOA"));
        root.the_POAManager().activate();
        CinemaPricingPOA servant=new CinemaPricingPOA() {
            @Override public int quote(int base,String format,String category,int quantity,int promotion)
                throws InvalidQuote {
                try { return Pricing.quote(base,format,category,quantity,promotion); }
                catch (IllegalArgumentException e) { throw new InvalidQuote(e.getMessage()); }
            }
        };
        NamingContextExt context=NamingContextExtHelper.narrow(contextRef);
        context.rebind(context.to_name("CinemaPricing"),root.servant_to_reference(servant));
    }
}
