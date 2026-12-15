package com.posdesktop.pos.facturacion.electronica.dian.transport;
import com.posdesktop.pos.invoicing.infrastructure.signature.DianSoapEnvelope;
import org.springframework.stereotype.Component;
@Component
public final class DianProductionGateway implements DianTransportGateway {
    private final DianHttpGateway http;
    public DianProductionGateway(DianHttpGateway http){this.http=http;}
    @Override public String mode(){return "PRODUCCION";}
    @Override public Response exchange(DianSoapEnvelope.Request request,Context context){return http.exchangeAt(DianHttpGateway.PRODUCTION,request,context);}
}
