# Pruebas de ventas y recolección

## Preparación

Inventariar las ventas, rondas, cobros, devoluciones y anulaciones del negocio. Separar los cobros de deudas de apertura. Registrar las cantidades iniciales de los catálogos, galpones, aperturas, conteos y cierres. Para la limpieza del piloto, eliminar únicamente los movimientos autorizados y comprobar las versiones de los documentos antes de borrarlos.

## Casos y resultados esperados

| Caso | Datos o acción | Criterio de aceptación |
|---|---|---|
| Ronda por galpón | Apertura ficticia de 50 huevos. Norte recoge 72 y descarta 2. Sur recoge 48. | 118 aptos, 2 descartados, 168 huevos disponibles. Las filas conservan su galpón. |
| Ronda inválida | Registrar más descartes que huevos recogidos o usar un galpón inactivo. | La operación se rechaza; una ronda por lote debe quedar completa o ausente. |
| Venta mixta | Vender 2 cubetas AA a $18.000 y 1 A a $16.000. | 3 cubetas, $52.000 vendidos, 90 huevos descontados una sola vez. Quedan 78 huevos. |
| Contado | Elegir un medio activo y guardar la venta. | Un documento de venta y un cobro vinculado por el total. El dinero entra al medio seleccionado. |
| Fiado | Vender 3 cubetas AA a $18.000 al cliente ficticio Ana el 31 de diciembre. Probar también sin cliente. | Con cliente quedan $54.000 por cobrar y cero cobrado. Sin cliente se rechaza. |
| Cobro entre meses | Cobrar el fiado el 1 de enero. Repetir el cobro. | Diciembre conserva la venta; enero registra $54.000 en cobros. Cartera en cero. El segundo intento no crea otro ingreso. |
| Corrección y anulación | Corregir contado a fiado, intentar anular solo una parte y repetir con el lote completo. Probar los permisos de operador y administrador. | La corrección conserva los huevos vendidos y anula el cobro original. La anulación completa excluye los movimientos vinculados de las sumas y restituye los huevos. |
| Sin conexión | Guardar sin red, reconectar y comprobar aceptación o rechazo. | Pendiente antes de confirmar, sin duplicados al sincronizar. Un rechazo deja información para identificar el registro. |
| Presentación en Android | Abrir Recolección y Ventas, inspeccionar historiales, filtro Por cobrar y acción Registrar cobro. | Los historiales reflejan los datos del negocio. El cobro requiere fecha y medio. |

## Ejecución y cierre

Usar el proyecto desechable `demo-egglytics-test` para las pruebas de reglas y datos ficticios. Ejecutar las pruebas de dominio y de las pantallas Android para inventario, caja, cartera y sincronización. Registrar qué se comprobó en el dispositivo y qué se comprobó mediante automatización. Al terminar, vaciar los documentos del emulador, verificar que el piloto sigue sin los movimientos borrados y comparar los registros conservados con el inventario inicial.

## Resultado del 3 de diciembre de 2026

- **Piloto.** Se borraron en un lote 4 ventas, sus 3 cobros y 2 recolecciones. La lectura posterior devolvió cero ventas, cobros, devoluciones, recolecciones y anulaciones. Los identificadores y fechas de modificación de los 27 documentos conservados coincidieron antes y después.
- **Pruebas automatizadas.** Pasaron 89 pruebas de aplicación y dominio y 55 de reglas de Firestore. No hubo pruebas omitidas. Tras borrar los datos ficticios, la consulta administrativa al emulador devolvió cero colecciones.
- **Teléfono.** Inicio mostró cero huevos recolectados, cero vendido, cero cobrado y cero por cobrar. Ventas e Historial de recolección mostraron cero registros. El filtro Por cobrar mostró «Sin ventas por cobrar». Los movimientos ficticios se probaron mediante automatización. En el teléfono se verificaron la navegación y la lectura del piloto.
- **Inventario inicial.** El negocio conserva sus tres galpones. No había una apertura de huevos antes de la limpieza. Inicio mostró «Sin apertura confirmada», distinto de un inventario contado de cero huevos.
