package com.posdesktop.pos.facturacion.electronica.certificates;
import org.springframework.stereotype.Component;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
@Component
public final class HttpRevocationGateway implements RevocationGateway {
 private static final ExecutorService DNS=new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8),r->{var t=new Thread(r,"fiscal-revocation-dns");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
 private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).proxy(new ProxySelector(){public List<Proxy> select(URI u){return List.of(Proxy.NO_PROXY);}public void connectFailed(URI u,SocketAddress s,java.io.IOException e){}}).build();
 public static void allowed(URI uri,Set<String> hosts){try{String host=uri.getHost();if(!Set.of("http","https").contains(uri.getScheme())||uri.getUserInfo()!=null||uri.getFragment()!=null||host==null||!hosts.contains(host.toLowerCase(Locale.ROOT))||uri.getPort()!=-1&&uri.getPort()!=("https".equals(uri.getScheme())?443:80))throw new IllegalArgumentException("La dirección de revocación no pertenece a un dominio y puerto aprobados.");
  for(var address:resolve(host))if(privateAddress(address))throw new IllegalArgumentException("No se consultan servicios de revocación en direcciones privadas, locales o reservadas.");
 }catch(IllegalArgumentException e){throw e;}catch(Exception e){throw new IllegalArgumentException("No se pudo resolver el dominio de revocación autorizado.");}}
 private static InetAddress[] resolve(String host)throws Exception{Future<InetAddress[]> task=DNS.submit(()->InetAddress.getAllByName(host));try{return task.get(3,TimeUnit.SECONDS);}finally{if(!task.isDone())task.cancel(true);}}
 static boolean privateAddress(InetAddress address){var b=address.getAddress();if(address.isAnyLocalAddress()||address.isLoopbackAddress()||address.isLinkLocalAddress()||address.isSiteLocalAddress()||address.isMulticastAddress())return true;if(b.length==4){int a=b[0]&255,c=b[1]&255;return a==0||a==100&&c>=64&&c<=127||a==192&&c==0&&((b[2]&255)==0||(b[2]&255)==2)||a==198&&(c==18||c==19||c==51&&(b[2]&255)==100)||a==203&&c==0&&(b[2]&255)==113||a>=224;}return (b[0]&0xe0)!=0x20||b[0]==0x20&&b[1]==0x01&&b[2]==0x0d&&b[3]==(byte)0xb8;}
 @Override public byte[] fetch(URI uri,Set<String> hosts,byte[] request){allowed(uri,hosts);var b=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(7));if(request==null)b.GET().header("Accept","application/pkix-crl, application/octet-stream");else b.POST(HttpRequest.BodyPublishers.ofByteArray(request)).header("Content-Type","application/ocsp-request").header("Accept","application/ocsp-response");
  var future=client.sendAsync(b.build(),info->{if(info.statusCode()!=200)throw new IllegalArgumentException("El servidor de revocación no respondió HTTP 200; no se siguen redirecciones.");if(info.headers().firstValueAsLong("Content-Length").orElse(0)>10_000_000)throw new IllegalArgumentException("La respuesta de revocación excede 10 MB.");return new LimitedBody();});
  try{return future.orTimeout(8,TimeUnit.SECONDS).join().body();}catch(Exception e){future.cancel(true);throw new IllegalArgumentException("No se pudo consultar revocación dentro del límite de tiempo. El envío real queda bloqueado.");}
 }
 private static class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
  private final CompletableFuture<byte[]> result=new CompletableFuture<>();private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();private Flow.Subscription subscription;
  public CompletionStage<byte[]> getBody(){return result;}public void onSubscribe(Flow.Subscription s){subscription=s;s.request(1);}public void onNext(List<ByteBuffer> chunks){try{for(var chunk:chunks){if(bytes.size()+chunk.remaining()>10_000_000)throw new IllegalArgumentException("Respuesta demasiado grande.");byte[] part=new byte[chunk.remaining()];chunk.get(part);bytes.writeBytes(part);}subscription.request(1);}catch(Exception e){subscription.cancel();result.completeExceptionally(e);}}public void onError(Throwable e){result.completeExceptionally(e);}public void onComplete(){result.complete(bytes.toByteArray());}
 }
}
