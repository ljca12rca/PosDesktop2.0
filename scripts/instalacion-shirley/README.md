# Primera instalación: EL ANDINAZO / SHIRLEY RUIZ

Guía para un **PC nuevo y una base vacía**: PostgreSQL instalado en Windows, MongoDB en Docker y API incluida en el instalador del POS. No ejecutar el SQL inicial sobre una base restaurada o con información existente.

## Archivos que debes llevar al PC

- Instalador actualizado `POS Desktop-0.0.39.exe`.
- Esta carpeta completa: `README.md`, `application.yml` y `docker-compose.mongo.yml`.
- [posdesktop_shirley_primera_instalacion.sql](../sql/posdesktop_shirley_primera_instalacion.sql).

Puedes guardar estos cuatro archivos de configuración y SQL juntos en una carpeta del PC. Los comandos siguientes suponen que abriste PowerShell en esa carpeta. No abras todavía el aplicativo después de instalarlo.

## Credenciales y puertos

| Servicio | Dirección | Base | Usuario | Contraseña |
| --- | --- | --- | --- | --- |
| PostgreSQL en Windows | `localhost:15432` | `posdesktop` | `postgres` | `pos123` |
| MongoDB desde Windows | `localhost:27018` | `posdesktop_media` | `pos` | `pos123` |
| API local del instalador | `http://localhost:8083` | — | — | — |
| Acceso al POS | Ventana de login | — | `shirley` | La que definas en el SQL inicial |

Mongo autentica en **`admin`**, aunque guarda los documentos en **`posdesktop_media`**. Dentro de su contenedor utiliza el puerto `27017`; Windows accede mediante `27018`. Los usuarios de base de datos no son usuarios del login del POS. Estas son las credenciales acordadas para esta instalación; si las cambias debes actualizar también los archivos correspondientes.

## 1. Instalar PostgreSQL en Windows

Instala PostgreSQL (por ejemplo, versión 17) con sus herramientas de línea de comandos y, si lo deseas, pgAdmin. Durante la instalación configura:

- Usuario administrador: `postgres`.
- Contraseña: `pos123`.
- Puerto: **`15432`**.

Si ya lo instalaste en `5432`, puedes conservarlo y cambiar `spring.datasource.url` en el YAML a ese puerto, o modificar `port = 15432` en el `postgresql.conf` de esa instalación y reiniciar su servicio Windows. El puerto de pgAdmin debe coincidir con el del servidor. La plantilla entregada espera `15432`.

Comprueba la conexión desde PowerShell (ajusta `17` si instalaste otra versión):

```powershell
$psql = 'C:\Program Files\PostgreSQL\17\bin\psql.exe'
& $psql -h localhost -p 15432 -U postgres -W -d postgres -c 'SELECT current_user, version();'
```

Escribe `pos123` cuando pida la contraseña. Si falla, resuelve la conexión antes de continuar: cambiar la contraseña en el YAML no cambia la contraseña del servidor.

Crea la base una sola vez, si todavía no existe:

```powershell
& $psql -h localhost -p 15432 -U postgres -W -d postgres -v ON_ERROR_STOP=1 -c 'CREATE DATABASE posdesktop OWNER postgres;'
```

En pgAdmin, registra el servidor con los mismos datos y crea la base `posdesktop` con propietario `postgres`. No necesitas crear un rol PostgreSQL llamado `shirley` ni `pos`.

## 2. Levantar únicamente MongoDB con Docker

Instala y abre Docker Desktop con contenedores Linux. Debe estar funcionando cuando uses el POS. Puedes habilitar su inicio automático al entrar a Windows; el contenedor tiene política de reinicio `unless-stopped`.

En PowerShell, desde la carpeta que contiene el compose entregado:

```powershell
docker compose -f .\docker-compose.mongo.yml up -d
docker compose -f .\docker-compose.mongo.yml ps
```

No uses el compose general del repositorio para este caso: también inicia PostgreSQL y la API, que aquí corren directamente en Windows.

Comprueba la autenticación (pide la contraseña `pos123`):

```powershell
docker compose -f .\docker-compose.mongo.yml exec mongo mongosh --quiet --host 127.0.0.1 --port 27017 --username pos --authenticationDatabase admin --eval 'db.runCommand({ ping: 1 }).ok' --password
```

Debe mostrar `1`. El volumen persistente se llama `posdesktop_shirley_mongo_data`; guarda los archivos y documentos de Mongo aunque reinicies el contenedor. `posdesktop_media` se crea al escribir el primer documento, por lo que inicialmente puede no aparecer en el listado de bases.

Este compose es para Mongo nuevo. Si ya hay un Mongo con datos, conserva su contenedor, volumen y credenciales: no levantes otro sobre el mismo puerto. Cambiar `MONGO_INITDB_ROOT_USERNAME` o `MONGO_INITDB_ROOT_PASSWORD` **no cambia usuarios de un volumen ya inicializado**. No uses `down -v`, `docker volume rm` ni borres su volumen para resolver autenticación: eliminarías la información.

## 3. Preparar la configuración antes del primer arranque

Instala el POS y mantén el aplicativo cerrado. Con la misma cuenta Windows que lo va a utilizar, copia el `application.yml` entregado a su ubicación definitiva:

```powershell
$configDir = Join-Path $env:USERPROFILE 'posdesktop-media\config'
$configFile = Join-Path $configDir 'application.yml'
New-Item -ItemType Directory -Path $configDir -Force | Out-Null
if (Test-Path -LiteralPath $configFile) {
    throw 'Ya existe una configuracion local. Revisala antes de reemplazarla; esta guia es para un PC nuevo.'
}
Copy-Item -LiteralPath .\application.yml -Destination $configFile
notepad $configFile
```

El archivo ya tiene PostgreSQL `postgres/pos123`, Mongo `pos/pos123` con autenticación en `admin`, y API en `8083`. También contiene:

```yaml
spring:
  flyway:
    enabled: false
```

Esa propiedad está dentro del bloque `spring` existente: **no agregues otro bloque duplicado**. Es necesaria porque el SQL entregado instala el esquema completo manualmente y no crea historial Flyway. No habilites después las migraciones históricas, que incluyen datos de otro negocio; las actualizaciones de esta instalación manual requieren SQL específico.

La configuración Dataico de esta plantilla está deshabilitada y sin credenciales ni numeración de otro negocio. La contraseña de la sección técnica es `pos.configuracion.password`; puedes definirla entre comillas en el YAML, pero el botón continúa oculto. Esa contraseña es distinta de la contraseña del login y de las bases.

La API instalada usa este YAML local. Las actualizaciones conservan el archivo existente, por lo que no debes esperar que reinstalar cambie sus credenciales. Si había variables de entorno `SPRING_*`, `POS_*` u opciones de arranque personalizadas, revísalas si los valores efectivos no coinciden con el archivo.

## 4. Inicializar PostgreSQL para Shirley

Abre `posdesktop_shirley_primera_instalacion.sql` y cambia únicamente la contraseña del administrador al principio, en:

```sql
INSERT INTO instalacion_admin VALUES (
    'shirley',
    'SHIRLEY RUIZ',
    'CAMBIAR_CLAVE_ANTES_DE_EJECUTAR'
);
```

Define una contraseña propia de **12 caracteres como mínimo y 72 bytes UTF-8 como máximo**. Si incluye una comilla simple, escríbela doble dentro del literal SQL. El script rechaza el marcador sin cambiar. El usuario de acceso al POS será `shirley`.

Con el POS y la API detenidos, ejecuta el archivo completo contra `posdesktop`:

```powershell
$psql = 'C:\Program Files\PostgreSQL\17\bin\psql.exe'
& $psql -h localhost -p 15432 -U postgres -W -d posdesktop -v ON_ERROR_STOP=1 -f .\posdesktop_shirley_primera_instalacion.sql
if ($LASTEXITCODE -ne 0) { throw 'Fallo la instalacion SQL. Revisa el error antes de abrir el POS.' }
```

Aquí la contraseña solicitada es la de PostgreSQL: `pos123`. Debe finalizar con `COMMIT` y las consultas de validación: un administrador activo y Dataico deshabilitado. También puedes ejecutar el archivo completo en el Query Tool de pgAdmin conectado a `posdesktop`, sin envolverlo en otra transacción.

El SQL crea el esquema hasta V25, permisos, el usuario Shirley y la identidad de Consumidor final. No carga ventas, otros usuarios ni consecutivos anteriores. Si la base contiene tablas, aborta: no borres información para volverlo a ejecutar.

## 5. Abrir y verificar

1. Confirma que PostgreSQL y Docker Desktop estén funcionando y Mongo esté saludable.
2. Abre el POS: el instalador inicia su API local automáticamente.
3. Ingresa con `shirley` y la contraseña definida en el SQL.
4. Prueba crear un separado con teléfono/correo y cargar un soporte documental para validar Mongo.
5. Revisa una vista previa de impresión con la luz electrónica apagada: debe mostrar **EL ANDINAZO**, **SHIRLEY RUIZ**, **CR 50 A 5059 LC 102**, **CC. 21715113**.

Los datos del comprobante normal no cambian el emisor de facturación electrónica. Antes de habilitar Dataico configura la cuenta, credenciales y numeración reales de Shirley, y completa dirección/municipio de Consumidor final desde el POS si se requiere emitir electrónicamente.

## Diagnóstico rápido

Puertos de Windows:

```powershell
Test-NetConnection localhost -Port 15432
Test-NetConnection localhost -Port 27018
# Solo después de abrir el POS:
Test-NetConnection localhost -Port 8083
```

- Mongo no autentica: revisar `username: pos`, `authentication-database: admin`, contraseña y volumen original; comprobar con `mongosh` como arriba.
- PostgreSQL no autentica: comprobar con `psql` que estás llegando al servidor y puerto correctos.
- Mongo detenido: revisar Docker Desktop y `docker compose -f .\docker-compose.mongo.yml logs --tail 80 mongo`.
- Error de API: revisar `%USERPROFILE%\posdesktop-media\logs\api.log`.
- Antes de compartir logs, quitar contraseñas, tokens y datos personales.

Para respaldo conserva tanto PostgreSQL como Mongo y los archivos de `%USERPROFILE%\posdesktop-media`. Un `pg_dump` solo respalda PostgreSQL, no los documentos guardados en Mongo ni los archivos locales.
