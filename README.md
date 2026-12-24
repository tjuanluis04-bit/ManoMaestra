# ManoMaestra

Estudio para grabar y editar tutoriales en Android con manos animadas.

## Compilar el APK desde el teléfono

Hazlo en el navegador del teléfono (activa *Sitio de escritorio* si no ves alguna opción).

1. Crea una cuenta en github.com y un repositorio nuevo (puede ser privado).
2. Sube **ManoMaestra.zip** al repositorio (**Add file → Upload files**). No hace falta descomprimirlo.
3. Crea el flujo de compilación: **Add file → Create new file**, escribe como nombre
   `.github/workflows/apk.yml` y pega el contenido del archivo `apk.yml`. Guarda (**Commit changes**).
4. Abre la pestaña **Actions** y espera a que "Compilar APK" termine en verde (unos minutos).
5. Descarga **ManoMaestra.apk** en la sección **Releases** del repositorio.
6. Instálalo (Android te pedirá permitir apps de origen desconocido).

Si falla, abre el paso en rojo y copia el mensaje de error para poder corregirlo.

Para actualizar, sube un ZIP nuevo: se compila el más reciente.

## Primer uso

- **Mostrar sobre otras apps**: necesario para la mano y los controles flotantes. Si el interruptor
  sale bloqueado: Ajustes → Apps → ManoMaestra → menú ⋮ → *Permitir ajustes restringidos*.
- **Micrófono** (opcional) y **notificaciones** (para pausar o terminar desde la barra).

## Qué hace

**Grabar en vivo** — toca para que la mano pulse, mantén para una pulsación larga, arrastra para moverla;
pinta, dibuja flechas, resalta, numera pasos y encadena secuencias. La burbuja flotante cambia entre
*usar la app* y *dibujar encima*.

**Editar** — sobre una grabación o cualquier video:

- *Paso guiado*: un toque crea mano, número, globo y, si quieres, zoom.
- *Manos*: tocar, señalar, doble toque, mantener, deslizar, pintar y elegir color de una paleta.
- Pintura (marcador, resaltador, neón, aerosol), flechas, formas, foco, textos, zoom y efectos.
- Línea de tiempo: arrastra para moverte; mantén una ficha para moverla y estira su borde para cambiar
  cuánto dura.
- Exportar en original, 1080p o 720p.

**Tu propia mano** — en *Manos → Importar mi mano* puedes usar un dibujo tuyo (PNG, o sobre fondo blanco).

## Cosas a saber

- La burbuja de controles aparece en el video grabado (limitación de Android). Llévala a una esquina o
  activa *Controles discretos*.
- En videos importados con tramos totalmente quietos, la animación de la mano puede verse a saltos al
  exportar, porque el video original casi no tiene fotogramas en esos tramos.
- El APK se firma con una clave incluida en el proyecto, pensada para instalar a mano. Para publicar en
  Play Store, genera una propia y no la compartas.

## Licencias

Tipografía Poppins, © 2020 The Poppins Project Authors, bajo SIL Open Font License 1.1
(ver `licencias/Poppins-OFL.txt`). El resto de los dibujos e iconos son propios de este proyecto.
