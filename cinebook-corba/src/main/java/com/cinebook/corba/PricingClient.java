package com.cinebook.corba;

import cinebookPricing.*;
import org.omg.CORBA.ORB;
import org.omg.CosNaming.*;

public final class PricingClient {
    public static void main(String[] args) throws Exception {
        ORB orb=ORB.init(args,null);
        try {
            NamingContextExt names=NamingContextExtHelper.narrow(orb.resolve_initial_references("NameService"));
            CinemaPricing service=CinemaPricingHelper.narrow(names.resolve_str("CinemaPricing"));
            int actual=service.quote(14000,"PREMIUM","VIP",2,10);
            if (actual!=37800) throw new AssertionError("Unexpected quote: "+actual);
            System.out.printf(java.util.Locale.ROOT,"CORBA quote: %.3f TND for 2 Premium VIP tickets (10%% promotion)%n",actual/1000.0);
            try {
                service.quote(14000,"PREMIUM","VIP",0,10);
                throw new AssertionError("Expected InvalidQuote");
            } catch (InvalidQuote expected) {
                System.out.println("CORBA rejected invalid quantity: "+expected.reason);
            }
        } finally { orb.destroy(); }
    }
}
