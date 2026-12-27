# App Inter 2011

App Android del Inter de Mitente (escudo Inter 2011). Es un WebView con la app web en `app/src/main/assets/`.

Cada push a `main` compila el APK con GitHub Actions. Descarga directa del último APK: https://github.com/davidgonzalez95/App-Inter/releases/latest/download/Inter2011.apk

## Avisos de gol

Sin servidor: a la hora de cada partido una alarma arranca `Directo.java`, un servicio en primer plano que sigue conectado a Firebase mientras se juega y pone una notificación por gol. Entre partidos, `Avisos.java` mira cada 15 o 30 minutos si alguien ha empezado uno a mano. Las reglas (qué partido se juega, qué gol es nuevo) están en `Marcador.java`, sin dependencias de Android.

## Liga automática

La tarea «Actualizar la liga» (`.github/workflows/liga.yml`) lee la web de los Juegos Municipales dos veces al día, y más los fines de semana, y deja la clasificación, el calendario y los resultados en `liga.json`, en la rama `datos`. Los móviles lo bajan de ahí al abrir la app, sin instalar nada; si falla, siguen con lo último que tenían.

La división y el grupo salen de la ficha del equipo, que no cambia de temporada. Cuando la web publica una liga nueva, `liga.json` la añade y conserva las anteriores (la web las cierra), y la app abre sola la temporada en Estadísticas. El formato y las comprobaciones están en `liga/actualiza.py`; las pruebas, en `liga/pruebas.py`. Si la web cambia y no se puede leer, la tarea falla sin tocar los datos.

`app/src/main/assets/liga.js` es la copia que lleva el APK para la primera vez sin cobertura.

## Exportar a Excel

En Estadísticas y en Ajustes. `hojasXls()` (en `index.html`) junta los datos y `excel.js` hace el `.xlsx` sin librerías; en el móvil lo guarda `MainActivity` en Descargas.

## Datos compartidos

La convocatoria, la plantilla y los partidos con sus goles se guardan en Firebase Realtime Database, bajo `equipos/inter`. Está abierta a propósito: no hay que identificarse. `firebase/database.rules.json` son las reglas recomendadas (limitan el formato e impiden borrarlo todo de golpe); se pegan a mano en la consola de Firebase, no se publican solas.

La crónica, los comentarios y las fotos de cada partido van en `equipos/inter_cronicas` y `equipos/inter_fotos`, por la fecha del partido (o `2011-00-00` para una temporada entera de las que no tienen partidos sueltos) y aparte de `equipos/inter`, que cada móvil baja entero. Las fotos se reducen en el móvil a 2560 puntos de lado y 1,5 MB como mucho, con seis por partido, para no salir del plan gratuito (1 GB). Si en Firebase siguen las reglas de antes, que solo dejan 300.000 caracteres, la app sube una versión más pequeña. Si un Excel nuevo trae un día con varios partidos, hay que añadirlo a `DOBLES` en `index.html`, en el mismo orden, para que las fotos no puedan cambiar de partido. La crónica se puede dictar (`Dictado.java`) con el reconocimiento de voz del móvil: solo se guarda el texto.

Los dorsales de quienes ya no están en la plantilla van en `equipos/inter_cronicas/2000-00-00/cronica`, como texto JSON `{nombre: número}`, para no tener que cambiar las reglas.
