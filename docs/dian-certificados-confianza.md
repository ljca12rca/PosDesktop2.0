# Certificado real: confianza, identidad y revocación

Este incremento cierra la validación que faltaba entre la firma local y el transporte real. No cambia
Dataico ni instala autoridades de prueba. Se puede desarrollar y probar sin comprar el certificado;
la comprobación con el certificado comprado y la aprobación del set oficial siguen siendo externas.

## Qué comprueba el programa

- PKCS#12 con una única clave privada RSA de al menos 2048 bits, correspondiente al certificado.
- Cadena PKIX vigente con restricciones CA, uso de clave, algoritmos admitidos e intermedios completos.
  La raíz no se acepta por venir dentro del .p12: debe estar aprobada en la configuración del ambiente.
  También se fija la CA que expidió directamente el certificado, para no autorizar otras CA bajo una
  raíz compartida. No se descargan intermedios AIA automáticamente.
- Coincidencia exacta del NIT con un atributo firmado del sujeto, mediante el OID y formato publicados
  por la ECD. No se buscan subcadenas, no se usa el CN y no se confunde el serial criptográfico con el
  número de identificación. Admite NIT, NIT-DV, NIT seguido de DV y prefijo literal configurable.
- Revocación de cada certificado no raíz de la cadena. Primero intenta una CRL completa, firmada por
  la CA, vigente y de alcance aplicable. Rechaza certificados revocados, listas vencidas/futuras,
  listas de otro emisor, firmas inválidas, delta CRL sin base y extensiones críticas no soportadas.
- Si la CRL no está disponible, puede consultar OCSP. Verifica firma, respondedor autorizado,
  identificador de emisor y serial, fechas y estado GOOD. Un estado REVOKED detiene el proceso sin
  intentar convertirlo en positivo por otro método. UNKNOWN no se acepta. Un respondedor delegado
  requiere firma de la CA, uso digitalSignature, EKU OCSPSigning y extensión id-pkix-ocsp-nocheck;
  si su perfil no cumple, debe estar disponible la CRL completa de la CA.

La acreditación ECD se revisa **administrativamente contra ONAC**. La aplicación no ofrece una falsa
consulta automática del directorio: ADMIN registra la referencia oficial, fija certificados y huellas
contrastadas independientemente, confirma el alcance aplicable y limita la vigencia de esa revisión.
La criptografía valida la cadena aprobada; no puede inferir acreditación de un nombre, CN o enlace.

## Configuración desde POS

Con la luz encendida, ADMIN abre **Configuración electrónica → Certificado: confianza y habilitación**.
PRUEBAS y PRODUCCION tienen configuraciones separadas. El formulario usa los estilos existentes,
envuelve sus controles en pantallas estrechas y permite guardar con F8 y verificar con F9.

1. Solicita a la ECD los certificados públicos raíz y CA emisora, sus huellas SHA-256 oficiales,
   perfil de identificación del titular y dominios CRL/OCSP. Estos datos públicos pueden obtenerse
   antes de comprar el certificado personal. Verifica acreditación, alcance y vigencia en ONAC.
2. Selecciona los archivos CA (.cer/.crt/.pem/.der). El programa muestra la huella calculada para
   cotejarla; no rellena ni aprueba automáticamente la huella esperada. El certificado personal no
   sirve como raíz. Registra OID, prefijo literal y formato del NIT según el perfil de la ECD.
3. Registra dominios exactos CRL/OCSP de la ECD, separados por `;`, sin URL, comodines ni puertos.
   Marca la revisión de acreditación y guarda. Cambiar datos impide verificar hasta guardar otra vez.
4. Una vez adquirido, carga el .p12/.pfx y su contraseña en Credenciales protegidas del mismo ambiente.
   F9 verifica el certificado configurado. No envía facturas a DIAN ni correos. El informe detalla
   el resultado, NIT, huella, vigencia y referencias de evidencia; los fallos indican qué corregir.
5. Revisa la preparación indicada en la misma sección: emisor, software, Software PIN, clave técnica,
   TestSetId en PRUEBAS, resolución vigente, consecutivo confirmado y modo HABILITACION/PRODUCCION.
   Verificar presencia y estructura no confirma que los identificadores estén registrados en DIAN.

La confianza no se concede por marcar una casilla al importar un .p12. Configurar autoridades de
confianza es una operación administrativa sensible: no se deben aprobar CA ficticias, certificados
recibidos de fuentes desconocidas o huellas obtenidas del mismo archivo sin cotejo independiente.

## Firma, transporte y entrega

SIMULACION conserva la firma local y no consulta servicios de revocación ni abre conexiones DIAN.
En HABILITACION/PRODUCCION, firmar exige la validación completa y guarda su UUID en el snapshot
inmutable. Solo entonces se asigna ONAC_CHAIN_AND_REVOCATION_VALIDATED; los originales y las copias
anteriores LOCAL_CRYPTOGRAPHIC_ONLY se conservan. Cambiar a modo real requiere firmar una copia nueva.

Antes de **cada envío o consulta real**, se carga la identidad original, se coteja la huella del
paquete y se repite la validación de cadena, NIT y revocación. La transacción que reclama el intento
exige un informe aprobado del mismo certificado, emisor, ambiente y versión de política, con vigencia
máxima de cinco minutos y sin superar la vigencia de la evidencia. No basta con la etiqueta del XML.
El evento del envío referencia el UUID de validación. Los timeouts fiscales siguen permitiendo solo
consulta del intento original. También se revalida el certificado que firma un contenedor definitivo
de producción antes de la entrega. Aceptación DIAN y correo conservan sus comprobaciones propias.

No se mantienen transacciones de base de datos durante consultas CRL/OCSP. Se admiten únicamente
HTTP/HTTPS, dominios aprobados y puertos 80/443. Se bloquean destinos privados/locales/reservados,
credenciales en URL y redirecciones. Cada consulta tiene límites de conexión/lectura/tamaño; el
recorrido tiene presupuesto global de 30 segundos. Los endpoints deben responder directamente.
Se recomienda además restringir el egreso del servidor a los servicios de la ECD: una lista de
dominios y el cotejo DNS previo no sustituyen controles de red contra DNS rebinding.

Si no puede comprobarse revocación o cambia la política, el proceso falla cerrado. No se envía, no
se inventa aceptación y no se omite la comprobación para completar una venta. La venta local permanece
guardada y Seguimiento DIAN permite retomar la etapa cuando se resuelva la causa.

Cada informe conserva versión de política, certificados públicos, hashes y respuestas firmadas
CRL/OCSP utilizadas. No guarda la clave privada ni contraseña. El historial es inmutable en PostgreSQL.

## Actualización y límites de la verificación

Actualizar API y POS. Aplicar V20261214_1 después de V20261213_2 mediante Flyway o el SQL manual
coordinado con su historial. Está incluido en ambos consolidados. Crea únicamente configuración
vacía por ambiente e historial de validaciones; conserva ventas, clientes, credenciales y consecutivos.
No habilita automáticamente ninguna CA ni instala certificados ficticios en la base del usuario.

Las pruebas crean una CA y certificados **exclusivamente en memoria de los tests**. Comprueban cadena,
NIT, vigencia, revocación CRL/OCSP, falta de respuesta, auditoría, permisos y un envío firmado de
habilitación contra un gateway simulado. Incluyen regresión de ventas, ajustes, contingencia, SMTP e
impresión. No son el set oficial DIAN y no garantizan el perfil concreto del certificado aún no adquirido.

Verificación del 14 de diciembre de 2026: Maven `verify` correcto con 241 pruebas (70 núcleo,
131 API y 40 escritorio), sin fallos ni omisiones. Incluye 40 casos sobre PostgreSQL desechable,
17 casos nuevos de cadena/revocación/integración, control de permisos, auditoría inmutable y revisión
visual de la configuración. El SQL manual nuevo se ejecutó dos veces sin cambiar la huella de la
configuración fiscal existente. No se modificó la base del usuario ni se enviaron facturas oficiales.

Además se repitieron 18 pruebas del validador, integración y permisos tras acotar la resolución DNS,
y 21 pruebas de interfaz tras ajustar sus textos. API JAR y app-image de Windows generados correctamente.
El empaquetado usa `jlink --bind-services` e incluye los tres JAR de Bouncy Castle y proveedores nativos
disponibles. En este JDK SunEC está integrado en `java.base`; se verifica su funcionamiento real con
una prueba de firma EC y TLS 1.3 sobre el runtime empaquetado, sin depender del nombre de un módulo.

Fuentes técnicas:
[Política DIAN, Anexo 1.9, suplemento A](https://www.dian.gov.co/impuestos/factura-electronica/Documents/Anexo-Tecnico-Factura-Electronica-de-Venta-vr-1-9.pdf),
[Directorio oficial ONAC](https://onac.org.co/directorio-de-acreditados/),
[Java PKI](https://docs.oracle.com/en/java/javase/21/security/java-pki-programmers-guide.html),
[Bouncy Castle 1.87](https://www.bouncycastle.org/download/bouncy-castle-java/).
