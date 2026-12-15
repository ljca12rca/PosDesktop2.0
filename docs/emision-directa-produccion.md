# Preparación de producción DIAN: integración de los puntos 1–4

Conecta captura comercial, numeración reservada, transporte de producción y entrega definitiva.
No habilita conexiones fiscales reales con certificados de prueba. Confianza, identidad y revocación
del certificado real y habilitación oficial siguen pendientes.

## Uso desde el POS

1. Con la luz encendida, en **Editar cliente** registra responsabilidades del RUT (códigos separados
   por `;`) y régimen tributario. No se asignan por defecto a clientes existentes.
2. Añade artículos y abre **Impuestos · F4** en la tabla, o desde Valor unitario con una fila seleccionada.
   Selecciona IVA 19 %, IVA 5 %, exento, excluido u otros tributos porcentuales admitidos (INC, ICA, ICUI).
   Los precios se ingresan **sin impuestos**; el total suma los tributos. Se comparte el cálculo entre
   escritorio, API y XML. INC e ICUI se validan con los catálogos publicados. ICA no es retención.
   Tributos por unidad requieren otro perfil y se rechazan explícitamente en esta captura.
3. Guarda la configuración DIAN del ambiente. En **Consecutivo de emisión DIAN**, consulta y confirma
   el siguiente número libre de la resolución. Es independiente del número de previsualización y de
   Dataico. No permite retrocesos ni números fuera de rango; la reserva comprueba vigencia.
4. Al cobrar con DIAN directa, **Reservar número y preparar emisión · F8** usa los tributos, datos
   fiscales del cliente y pago guardados: contado, efectivo (`10`) o transferencia bancaria (`47`).
   No inventa crédito ni vencimientos. **Previsualizar sin reservar** conserva el formulario manual
   anterior; no consume números ni permite enviar la previsualización como factura de producción.
5. **Abrir documento · F9** permite firmar una copia y abrir Transporte DIAN. PRUEBAS usa
   `SendTestSetAsync`; PRODUCCION usa `SendBillAsync`, sin TestSetId y con destino oficial fijo.
   SIMULACION ensaya ambos contratos sin red. Recibir ZIP no acredita aceptación.
6. **PDF y correo** solo entrega definitivamente una copia de producción firmada con envío real
   aceptado y ApplicationResponse íntegro, correlacionado y confiable. El ZIP contiene XML, PDF,
   AttachedDocument firmado y respuesta DIAN. SMTP requiere acción explícita; aceptación del servidor
   no confirma lectura. Configurar SMTP no convierte una prueba en documento expedido.

Las ventas históricas sin clasificación no se convierten en exentas/excluidas: se bloquean para reserva
de emisión. El borrador permite el recorrido previo de clasificación explícita y cotejo de importes.
Los controles de numeración y transporte descritos corresponden a DIAN directa. Dataico conserva su
transporte; las líneas comerciales clasificadas incluyen los tributos porcentuales en su solicitud
y los conservan en el snapshot para reintentos.

## Reservas y recuperación

Configuración y venta se bloquean antes de reservar; XML, reserva y avance del contador se confirman
juntos. Repetir venta/ambiente devuelve el mismo documento. El contexto separa ambiente, NIT, prefijo
y resolución. En producción la operación bloquea una segunda emisión de la venta mediante Dataico.

El contador ZIP conserva la clave legada por modo/NIT/año; no reinicia al introducir producción.
Es independiente del consecutivo fiscal. Timeout o resultado incierto solo permiten consultar el
intento original, sin repetir POST.

Con rechazo definitivo real, corrige el cliente y usa **Corregir tras rechazo DIAN** en la evidencia
del documento original. Prepara otra versión con el mismo número sin avanzar el contador; requiere
ausencia de paquetes reales preparados, pendientes, inciertos o aceptados. Conserva reserva y versiones
anteriores y bloquea preparar copias obsoletas. Un rechazo simulado no autoriza una corrección real.

## Actualización

Actualizar API y escritorio. `V20261213_1__integracion_emision_directa.sql` requiere las cuatro
migraciones fiscales V20261119.1–.4. Es aditiva: no modifica datos comerciales históricos, credenciales,
cierres ni consecutivos Dataico. Agrega clasificación, datos fiscales del cliente, contadores y reservas;
amplía restricciones de transporte y protege la evidencia.

- Flyway: recurso bajo `pos-api/src/main/resources/db/migration`, si el despliegue integra Flyway
  y tiene su historial coordinado.
- Manual: `scripts/sql/V20261213_1__integracion_emision_directa.sql`, transaccional y repetible.
  También incorporada en ambos consolidados fiscales. Son caminos alternativos: coordinar el historial.
- `hibernate.ddl-auto=update` no reemplaza índices, restricciones y triggers del SQL.
- El instalador publica dependencias locales de Maven para incluir la versión actual de `pos-invoicing`,
  ahora compartida por escritorio y API.

## Verificación y límites

Pruebas con PostgreSQL desechable, certificados ficticios, SOAP simulado y SMTP loopback: impuestos,
cambio/cierre, reserva concurrente e idempotente, rango, inmutabilidad, separación de proveedores,
SOAP firmado de producción, recuperación, corrección tras rechazo y entrega definitiva con respuesta
firmada ficticia. La fixture positiva modela confianza ya verificada; no elimina el bloqueo real.
No se enviaron facturas a DIAN/Dataico ni correos a terceros ni se migró la base del usuario.

Los puntos 5–7 (Devolución/Anulación, contingencia y flujo completo) se describen en
[Continuidad y flujo fiscal](dian-continuidad-flujo.md). Se pueden ensayar localmente.
Siguen pendientes certificado real y verificación de su confianza/revocación, set oficial y
comprobación de interoperabilidad y operación real.

Contratos: [Anexo DIAN 1.9, sección 7](https://www.dian.gov.co/impuestos/factura-electronica/Documents/Anexo-Tecnico-Factura-Electronica-de-Venta-vr-1-9.pdf),
[servicio oficial de producción](https://vpfe.dian.gov.co/WcfDianCustomerServices.svc?wsdl).


## Actualización de certificados — 14 de diciembre de 2026

La validación de cadena, titular y revocación ya está implementada e integrada con la firma,
el transporte y la configuración del POS. Ver [Certificados y confianza](dian-certificados-confianza.md).
Los pendientes que requieren el certificado comprado son su configuración y comprobación reales,
el set oficial DIAN y la verificación operativa; las pruebas locales no equivalen a habilitación.
