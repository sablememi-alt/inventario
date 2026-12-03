# Inventario DBF (Android)

App para hacer conteos físicos de inventario con el celular. Lee los DBF de tu sistema desde una carpeta compartida de Windows y escribe el resultado en STOCK.

## Qué hace

1. **Configuración**: carpeta compartida (`\\IP\carpeta`), usuario y contraseña de Windows, nombres de los 5 DBF (ALMACEN, STOCK, PRODUCTOS, CODIGOS, PRECIOS) y carpeta de imágenes.
   El botón **"Probar conexión y leer campos"** abre los 5 archivos, lista sus campos y asigna solos los más comunes (CVE_ART, EXIST, ALMACEN…). Puedes cambiar cualquier asignación con las listas desplegables.
2. **Elegir almacén**: muestra los almacenes de ALMACEN.DBF.
3. **Conteo**: escanea con la cámara (o escribe el código, o usa un lector Bluetooth). Aparece la foto, la descripción, el precio y la existencia actual; capturas las piezas. Si escaneas el mismo producto otra vez, la cantidad se suma.
   - Con **Escaneo continuo**, la cámara se vuelve a abrir sola después de capturar cada cantidad.
   - El conteo se guarda en el teléfono mientras trabajas. Si se cierra la app, se recupera al volver a entrar al almacén.
   - Toca un renglón para corregir la cantidad o quitarlo.
4. **Finalizar conteo**: eliges entre
   - **AJUSTAR**: la existencia queda igual a lo contado (había 10, contaste 7 → queda 7).
   - **SUMAR**: lo contado se agrega (había 10, contaste 7 → queda 17).

   Antes de escribir se hace una copia `STOCK_aaaammdd_hhmmss.BAK` y se guarda una bitácora `CONTEO_<almacén>_<fecha>.csv` en la carpeta de datos. Las dos cosas se pueden desactivar.

## Cómo obtener el APK

### Opción A: GitHub, sin instalar nada
1. Crea un repositorio en github.com (puede ser privado) y sube **todo** el contenido de esta carpeta, incluida la carpeta oculta `.github`.
2. Entra a la pestaña **Actions**. La compilación "Compilar APK" arranca sola y tarda de 5 a 8 minutos.
3. Abre la ejecución terminada y descarga el artefacto **InventarioDBF-apk**. Es un .zip que trae el `app-release.apk`.
4. Pasa el APK al celular e instálalo. Android te pedirá permitir instalar apps de origen desconocido.

### Opción B: Android Studio
Abre la carpeta del proyecto, espera a que sincronice y usa **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.

## Preparar Windows

- Comparte la carpeta del sistema (clic derecho → Propiedades → Compartir → Uso compartido avanzado). En los permisos, da **Lectura y Escritura** al usuario que va a usar el celular. Si solo das Lectura, no se podrá aplicar el conteo.
- El celular debe estar en la misma red Wi-Fi. Usa la **IP** del servidor (`\\192.168.1.10\Sistema\Datos`), no el nombre del equipo.
- Si Windows no tiene contraseña en ese usuario, crea un usuario con contraseña: Windows no permite entrar sin contraseña por red.

## Advertencias importantes

- **Prueba primero con una copia de los DBF** en otra carpeta compartida.
- Al aplicar, la app modifica directamente el campo de existencia de STOCK. Hazlo cuando no se estén haciendo ventas o movimientos en el sistema. Si otro programa tiene el archivo bloqueado, la app te lo avisa y no cambia nada.
- Si un producto contado **no tiene registro en STOCK** para ese almacén, por defecto no se aplica y sigue en la lista. Si activas "Agregar a STOCK los productos que no tengan registro", la app agrega el registro, pero tendrás que **reindexar** en tu sistema si usa índices (.CDX, .NTX, .MDX).
- Si los acentos o la Ñ se ven mal, cambia la "Codificación de texto" (normalmente CP850 para sistemas de DOS/Clipper y CP1252 para FoxPro de Windows).
- La contraseña de Windows se guarda dentro de la app en el teléfono.

## Estructura

```
app/src/main/java/com/inventario/dbf/
  data/Dbf.kt          lectura y escritura de DBF (dBase/Clipper/FoxPro)
  data/StockWriter.kt  aplica AJUSTAR/SUMAR en STOCK
  data/Repository.kt   acceso SMB (jcifs-ng), carga de catálogo e imágenes
  data/Config.kt       configuración y campos de cada DBF
  AppViewModel.kt      lógica de pantallas
  ui/                  pantallas (Configuración, Almacenes, Conteo)
```
