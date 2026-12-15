package com.posdesktop.pos.facturacion.electronica.certificates;
import java.net.URI;
import java.util.Set;
public interface RevocationGateway { byte[] fetch(URI uri,Set<String> allowedHosts,byte[] ocspRequest); }
