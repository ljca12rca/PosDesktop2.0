package com.posdesktop.pos.facturacion.electronica.delivery;
import java.util.UUID;
public interface FiscalMailGateway {
 default void sendContingency(FiscalDeliverySettingsService.Credentials settings,UUID requestId,String recipient,String number,byte[] bundle){throw new IllegalArgumentException("El transporte no admite entrega en contingencia.");}
 void send(FiscalDeliverySettingsService.Credentials settings,UUID requestId,String recipient,String number,byte[] bundle);
 default void send(FiscalDeliverySettingsService.Credentials settings,UUID requestId,String recipient,String number,byte[] bundle,boolean official){
  if(official)throw new IllegalArgumentException("Este transporte no admite entrega definitiva.");send(settings,requestId,recipient,number,bundle);
 }
}
