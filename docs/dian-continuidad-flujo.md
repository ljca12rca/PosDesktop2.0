# Puntos 5–7: ajustes, contingencia y flujo completo

Implementación local para terminar y ensayar las funciones previas al certificado real.
No equivale a habilitación DIAN. SIMULACION no abre conexiones fiscales; un certificado ficticio
mantiene el alcance LOCAL_CRYPTOGRAPHIC_ONLY y no permite envíos reales ni documentos definitivos.

## 5. Devolución y Anulación

La búsqueda admite facturas DIAN por número o cliente, además de Dataico. En PRODUCCION exige
una aceptación real, con ApplicationResponse firmado, correlacionado y confiable. Una respuesta
simulada no habilita ajustes de producción. Incluye originales de contingencia aceptados; un papel
transcrito conserva su referencia CUDE, en lugar de etiquetarla como CUFE.

F2 busca; Enter selecciona; 1/2/3 (también numérico) seleccionan operación; flechas recorren artículos;
Enter edita; +/− ajustan unidades; * toma las disponibles; F6 revisa; F7 configura numeración (ADMIN);
F8 guarda; F9 procesa; F10 abre evidencia. Firma y transporte admiten NC/ND de PRODUCCION con su
reserva propia, sin reutilizar la numeración de la venta. Dataico conserva su adaptador e historial.

Las cantidades ya reservadas no pueden devolverse otra vez. Descartar se permite únicamente sin
envíos inciertos, pendientes o aceptados. La factura original se conserva. No se genera una nota
durante una contingencia activa: debe prepararse al restablecer el servicio.

## 6. Contingencia

Con la luz encendida abre **Contingencia**. ADMIN declara origen, ambiente, inicio real y evidencia.
No se declara automáticamente por timeout: DIAN requiere condiciones específicas para esa detección.
Esta implementación usa declaración expresa respaldada por aviso oficial o evidencia documental.

- **Facturador / tipo 03:** adjunta declaración PDF firmada por el representante y referencia de su
  comunicación; la firma manuscrita del PDF y la autorización de talonario deben comprobarse fuera
  del programa. F4 transcribe número, prefijo, resolución y rango de papel, vigencia, fecha original,
  cliente, artículos, tributos y pago. Se calcula CUDE con el PIN de software, no con clave técnica.
  Puedes importar una venta todavía inexistente o vincular una venta local sin duplicarla. Importar
  afecta su fecha original y sincroniza un cierre existente de ese día. Vincular coteja impuestos e
  importes originales; una venta sin clasificación exige selección explícita, sin alterar sus datos.
- **DIAN / tipo 04:** registra enlace HTTPS de dian.gov.co o PDF del aviso oficial. Las nuevas ventas
  del flujo usan una copia tipo 04 con el mismo número y CUFE. F6 permite convertir un original sin
  intento incierto: conserva la evidencia y descarta paquetes todavía no enviados de la copia previa.
  No convierte ni reenvía automáticamente una factura cuyo resultado se desconoce.
- **Entrega tipo 04:** contenedor firmado sin ApplicationResponse inventado. En pruebas está marcado
  sin validez fiscal. La entrega previa real exige certificado con confianza y revocación verificadas;
  el certificado ficticio no supera esa condición. La representación y correo distinguen contingencia
  pendiente de validación de documento aceptado.
- **Restablecimiento / F3:** registra la hora real, inmutable. La cola muestra un plazo interno
  conservador de 48 horas desde el restablecimiento, y alerta vencimientos sin impedir transmitir.
  F9 procesa el documento pendiente con SendBillSync. La firma, paquete y consultas quedan guardados.
  Mientras siga activa, el programa bloquea nuevos envíos; permite consultar intentos anteriores.
  El operador debe revisar el aviso oficial cada 30 minutos; no hay monitor automático de la DIAN.

La evidencia admite PDF legible sin contraseña de máximo 2 MB. Declaración y transcripción son
inmutables. Un mismo requestId, papel o venta no crea otra transcripción. Un mismo emisor no puede
tener dos contingencias activas en el mismo ambiente.

## 7. Flujo completo y recuperación

ADMIN configura **Configuración electrónica → Flujo de venta DIAN**: procesamiento al cobrar,
ambiente, papel y correo automático. Se instala desactivado; PRUEBAS/80 mm son las preferencias
iniciales, sin cambiar la selección Dataico existente. Confirma antes el siguiente consecutivo en
Consecutivo de emisión DIAN. Configura certificado de prueba y transporte SIMULACION para ensayar.

Con DIAN directa y flujo activo, cobrar guarda primero la venta local y después ejecuta:
reserva → XML → firma → paquete → envío → consulta → entrega. **Seguimiento DIAN** muestra número,
cliente, ambiente, etapa y resultado. F5 actualiza; F9 continúa; F10 abre XML, PDF, firma y correo.
Puedes retomar una operación tras reiniciar el POS. El seguimiento conserva cliente, empresa,
ambiente, modo, papel y destinatario iniciales; no se redirige a otra cuenta al cambiar configuración.

Cada transición se confirma antes de la siguiente acción externa, sin mantener bloqueos durante
HTTP/SMTP. Un intento incierto solo se consulta; no se reserva otro número ni se repite POST. Se
reutilizan las identidades de entrega para impedir duplicación de correo. En contingencia tipo 04,
la entrega previa y la posterior validada tienen identidades estables diferentes y evidencia propia.

El check de imprimir pertenece a cada venta. Desmarcar cancela esa impresión; volver a marcarlo
no reactiva una anterior. El flujo descarga el PDF propio de DIAN directa y lo imprime a tamaño real
si está disponible. Dataico continúa usando su PDF. Si la validación tarda, el seguimiento queda
pendiente para retomarlo; no se informa como rechazo por un timeout. El servidor SMTP solo confirma
aceptación del mensaje, nunca lectura ni llegada a la bandeja.

## Instalación y pruebas

Actualizar API y escritorio. Aplicar V20261213_2 después de V20261213_1, mediante Flyway **o** el
SQL manual coordinado con su historial. El SQL manual está en scripts/sql y ambos consolidados
lo incluyen. Es aditivo; conserva configuración, ventas, usuarios, numeraciones y evidencia previa.

Las pruebas usan PostgreSQL desechable en 127.0.0.1:55445/posdesktop_fiscal_test, certificados
ficticios, SOAP simulado y SMTP loopback. Cubren CUDE del ejemplo oficial, UBL tipo 03/04,
contenedor sin respuesta inventada, NC/ND en producción simulada, no duplicación de ventas,
inmutabilidad, concurrencia, recuperación y bloqueos de envío real. La confianza positiva del
certificado y ApplicationResponse se modela exclusivamente como fixture de prueba.

Verificación del 13 de diciembre de 2026: Maven `verify` correcto, 221 pruebas (70 núcleo fiscal,
112 API, 39 escritorio), sin fallos ni omisiones. Incluye 39 casos sobre PostgreSQL real desechable
y revisión visual de seguimiento, cola y modal con botones fuera del área desplazable. El SQL manual
V20261213_2 se ejecutó dos veces sobre esa base sin cambiar la huella de configuración cifrada.

Quedan para el cierre: certificado real y verificación de cadena/identidad/revocación, ejecución y
aprobación del set oficial DIAN, y comprobaciones de interoperabilidad y operación reales. No se
deben retirar los bloqueos LOCAL_CRYPTOGRAPHIC_ONLY para sustituir esas verificaciones.

Referencias oficiales consultadas:
[Anexo técnico 1.9, secciones 11.4.1 y 12](https://www.dian.gov.co/impuestos/factura-electronica/Documents/Anexo-Tecnico-Factura-Electronica-de-Venta-vr-1-9.pdf),
[contingencia tipo 04](https://www.dian.gov.co/impuestos/factura-electronica/Documents/Contingencia_T4.pdf),
[Resolución 227 de 2025](https://www.dian.gov.co/normatividad/Normatividad/Resoluci%C3%B3n%20000227%20de%2023-09-2025.pdf).


## Actualización de certificados — 14 de diciembre de 2026

La validación de cadena, titular y revocación ya está implementada e integrada con la firma,
el transporte y la configuración del POS. Ver [Certificados y confianza](dian-certificados-confianza.md).
Los pendientes que requieren el certificado comprado son su configuración y comprobación reales,
el set oficial DIAN y la verificación operativa; las pruebas locales no equivalen a habilitación.
