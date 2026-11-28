# Comandero MR — app Android para meseros sobre MRTienda (DBF)

App tipo *SoftRestaurant Móvil*: los meseros inician sesión con los usuarios de **PAREA.DBF**,
ven las mesas abiertas (**COMUNES\PENDIENT.DBF**), abren cuentas y capturan productos
(**PRODUCTO / PRECIOS / CODIGOS**). Todo se lee y escribe **directo en la carpeta compartida
de la PC con Windows** (SMB), sin servidor intermedio, y se refresca solo cada pocos segundos.

## Funciones

| Pantalla | Qué hace |
|---|---|
| **Configuración** (engrane + PIN, por defecto `1234`) | *Buscar en la red* (escanea la subred Wi-Fi por equipos con carpetas compartidas), *Ver compartidos*, *Buscar archivos de MRTienda automáticamente* (localiza la carpeta con PRODUCTO.DBF + PAREA.DBF y su subcarpeta COMUNES), explorador de carpetas, escala de precios, almacén, IVA, intervalo de actualización, *Probar conexión*. |
| **Inicio de sesión** | Tarjetas con los usuarios de PAREA que tienen rol Comandero, Mesero (VENDEDOR), Capitán, Cajero o Admin. Valida la contraseña de PAREA y respeta las restricciones de días/horario (LIMITAR, LUN…DOM, HORAI/HORAF). |
| **Mesas** | Cuentas abiertas de PENDIENT (no pagadas ni borradas): mesa, total, hora, comensales, mesero. Las del usuario se resaltan; filtro «Solo mías». *Nueva mesa* abre cuenta. |
| **Cuenta** | Catálogo por departamento con buscador y lector de código de barras (PLU / alterno de CODIGOS). Toque = agrega 1; toque largo = cantidad + comentario para cocina. Las partidas quedan «por enviar» hasta pulsar **Enviar comanda**. Cancelar partidas (si ya se enviaron a cocina, solo capitán/admin). En tablet se ve catálogo y cuenta lado a lado. |

«Tiempo real»: cada *N* segundos (configurable) la app revisa la fecha/tamaño de PENDIENT.DBF,
del folio abierto y del catálogo; si algo cambió en la PC (otra tableta, la caja, un cambio de
precio) recarga. Si la caja cobra la mesa, la app avisa y regresa a Mesas.

## Cómo escribe en tus archivos

Analicé los archivos que enviaste y la app replica exactamente lo que hace MRTienda:

* **Formato**: dBase III (0x03), página de códigos DOS 850 (acentos y Ñ correctos), campos de
  texto de más de 255 caracteres con la convención Clipper.
* **Abrir mesa** → crea `COMUNES\PDnnnnnn.DBF` con la misma estructura que tus folios (copiada de
  un folio existente; si no hay, de una plantilla incluida) y agrega el registro en PENDIENT con:
  `FILE`, `FOL_CTA_P` (siguiente consecutivo), `REF` = nombre de la mesa, `COMENSALES`,
  `COD_VENDED/DES_VENDED` y `COD_CAJERO/DES_CAJERO` = mesero, `FECHA_AP/HORA_AP`, `COD_ESCALA`,
  `COD_ALMA`, `FOL_ORDEN`, `NUM_CONT='0000'`.
* **Enviar comanda** → agrega una partida por producto al folio (`COD_PROD, DES_PROD, DES_CANTAR,
  PRECIO, CANTIDAD, IMPORTE, IVA, COD_IVA, COD_PLU, ID_SAT_*, COD_FAMILI, COD_DEPTO, COSTO,
  OBSERVAR`=comentario, `HORACAPTUR`, `COD_VENDED`, `IMPRESO=.F.`) y recalcula en PENDIENT
  `ARTS`, `IMPORTE_MN`, `IMPORTE_DL` e `IVA` (precios con IVA incluido: verificado contra tu
  cuenta PD045093: 41,230.00 → IVA 5,686.90).
* **Cancelar partida** → la marca como borrada (`*`), como `DELETE` en Clipper.
* **Bloqueos**: antes de escribir pide bloqueo de rango por SMB con el esquema Clipper/Harbour
  (offset 1,000,000,000 + registro), el mismo que usan los programas Clipper. El consecutivo de
  folio se calcula **dentro** del bloqueo. Probado con 3 «tabletas» simultáneas abriendo 75
  cuentas: 0 registros perdidos, 0 folios repetidos.

## ⚠️ Antes de usarlo en producción

1. **Prueba con una copia** de la carpeta de MRTienda (compártela con otro nombre y apunta la app
   ahí), y verifica en la caja que las mesas abiertas desde la tableta se ven y se cobran bien.
2. **Índices**: revisa si en COMUNES hay archivos `PENDIENT.NTX`, `.CDX` o `.IDX`. Tus DBF no
   tienen índice estructural, pero si MRTienda usa índices externos para PENDIENT, hay que
   reindexar o confirmar que el programa los regenera; avísame y lo ajusto.
3. **Supuestos que conviene confirmar** (son ajustes de una línea en `MrTiendaRepository.kt`):
   * `REF` se usa como nombre de mesa (máx. 10 caracteres).
   * `FOL_CTA_P` = mayor folio en PENDIENT + 1. Si MRTienda guarda el consecutivo en otra tabla
     (p.ej. de parámetros), mándamela para usar el mismo contador.
   * IVA fijo configurable (16 %, código `02`), porque PRODUCTO no trae la tasa por producto.
   * Los nombres de departamentos se leen de `DEPTOS.DBF`/`DEPTO.DBF` si existen; si no, se ve
     «Depto 011». Envía esa tabla si tiene otro nombre.
   * La impresión de comanda en cocina la sigue haciendo la PC (las partidas llegan con
     `IMPRESO=.F.`).

## Preparar la PC con Windows

1. Clic derecho en la carpeta de MRTienda → *Propiedades → Compartir → Uso compartido avanzado*
   → Compartir esta carpeta → *Permisos*: el usuario que usará la tableta con **Lectura y
   escritura** (Control total no es necesario).
2. Usa un usuario de Windows con contraseña (Windows 10/11 bloquea el acceso de invitado).
3. Red privada y «Uso compartido de archivos e impresoras» activado en el firewall (puerto 445).
4. IP fija o reservada en el router para la PC, así la tableta siempre la encuentra.

## Compilar el APK

**Opción A — GitHub (sin instalar nada):** sube esta carpeta a un repositorio de GitHub. La
acción *Compilar APK* (`.github/workflows/build-apk.yml`) corre sola; al terminar descarga el
artefacto **ComanderoMR-apk** desde la pestaña *Actions* e instálalo en la tableta (permitir
«orígenes desconocidos»).

**Opción B — Android Studio:** *File → Open* esta carpeta, espera la sincronización de Gradle y
*Build → Build APK(s)*. Requiere Android Studio Ladybug o más nuevo (AGP 8.7, JDK 17).

Requisitos del equipo: Android 8.0 o superior, en la misma red que la PC.

## Estructura

```
app/src/main/java/mx/comandero/
  dbf/Dbf.kt                  lector/escritor dBase III (DOS 850, Clipper)
  dbf/FileStore.kt            abstracción de archivos + escritura con bloqueos (DbfWriter)
  data/MrTiendaRepository.kt  login, catálogo, mesas, comandas (sin dependencias de Android)
  net/SmbFileStore.kt         acceso SMB2/3 a la carpeta compartida (smbj)
  net/NetworkScanner.kt       búsqueda de PCs en la red
  MainViewModel.kt, AppConfig.kt, MainActivity.kt, ui/*  interfaz (Jetpack Compose)
app/src/test/                 pruebas contra una copia local de los DBF
```

Para correr las pruebas de humo contra tus archivos: copia la estructura a una carpeta
(`MRTIENDA\*.DBF` y `MRTIENDA\COMUNES\*.DBF`) y ejecuta `RepoSmokeTest.kt` / `ConcurrencyTest.kt`
con esa carpeta como argumento.
