#!/usr/bin/env python3
"""Lee la liga del Inter en la web de los Juegos Municipales de Las Rozas y la deja en liga.json.

Uso: python actualiza.py CARPETA   (la rama `datos`; ahí están liga.json, que leen los móviles, y estado.json, que solo usa este programa)

La ficha del equipo no depende de la temporada: de sus partidos salen la división y el grupo, y de uno de ellos, la competición.
Si algo no cuadra se sale con error y sin escribir nada: los móviles siguen con los últimos datos buenos.

liga.json: {v, act, temps: [{t, div, gr, url, m, c}], esc: {equipo: escudo}}
  t: temporada (0 = 2011/12) · una por temporada, y las que ya acabaron se quedan guardadas, porque la web las cierra
  m: [jornada, fecha, hora, campo, local, visitante, goles local, goles visitante, id, clave]
     clave: con la que la app guarda lo apuntado en un partido del Inter; solo está si no es la fecha (ver claves())
  c: [equipo, PJ, puntos, GF, GC, G, E, P, sanción]
"""
import base64, html, http.cookiejar, io, json, os, re, sys, time, urllib.error, urllib.parse, urllib.request
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

WEB = 'https://juegosmunicipales.lasrozas.es/es'
NUBE = 'https://inter-c03a6-default-rtdb.europe-west1.firebasedatabase.app/equipos'
EQUIPO, ME = 9520, 'Inter de Mitente'
MADRID = ZoneInfo('Europe/Madrid')
MES = {m: i for i, m in enumerate('ene feb mar abr may jun jul ago sep oct nov dic'.split(), 1)}
# Nombres que la app escribe a su manera. Los escudos de estos equipos ya van dentro de la app.
NOMBRES = {
    'Trenbolona FC': 'Trenbolona FC', 'PASATHEUNIKOS C.F': 'Pasatheunikos C.F.', 'Maracatón CF': 'Maracatón CF',
    'JÄGGER DE MÚNICH': 'Jägger de Múnich', 'CONSEJO DE SABIOS FC': 'Consejo de Sabios FC', 'West Jamón': 'West Jamón',
    'INTER DE MITENTE': ME, 'BILAWAL FC': 'Bilawal FC', 'Racing de Las Rozas': 'Racing de Las Rozas',
    'Malakito de Memphis': 'Malakito de Memphis', 'Los Andes F.C': 'Los Andes F.C.', 'Club Deportivo La Sierra': 'CD La Sierra',
    'ALWAYS FLYING F.C.': 'Always Flying F.C.'}


class Error(Exception):
    pass


# ---------- web ----------
_web = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
_web.addheaders = [('User-Agent', 'Mozilla/5.0 (compatible; liga-bot/1.0)')]


def baja(url, datos=None, tope=8_000_000):
    cuerpo = urllib.parse.urlencode(datos).encode() if datos else None
    for i in range(3):
        try:
            time.sleep(1 + 15 * i)
            with _web.open(urllib.request.Request(url, cuerpo, {'X-Requested-With': 'XMLHttpRequest'} if datos else {}), timeout=60) as r:
                b = r.read(tope + 1)
                if len(b) > tope:
                    raise Error('respuesta demasiado grande: ' + url)
                return r.geturl(), b
        except (urllib.error.URLError, OSError) as e:
            fallo = e
    raise Error(f'no se puede leer {url}: {fallo}')


def pagina(url, datos=None):
    u, b = baja(url, datos)
    return u, b.decode('utf-8')


# ---------- lectura ----------
def limpio(t):
    return re.sub(r'\s+', ' ', html.unescape(re.sub(r'<[^>]+>', ' ', t))).strip()


def uno(patron, t, que):
    m = re.search(patron, t, re.S)
    if not m:
        raise Error('la web ha cambiado: no aparece ' + que)
    return m.group(1)


def fecha(t):
    """'10 Ene 27,  18:00' o 'Domingo, 10 Ene 2027, 18:00' -> ('2027-01-10', '18:00')"""
    m = re.search(r'(\d{1,2}) ([A-Za-z]{3})[a-z]* (\d{2,4})(?:,\s*(\d{1,2}:\d{2}))?', t)
    if not m or m[2].lower() not in MES:
        raise Error('fecha que no se entiende: ' + t[:60])
    return f'{int(m[3]) % 100 + 2000}-{MES[m[2].lower()]:02d}-{int(m[1]):02d}', (m[4] or '12:00').zfill(5)


def temporada(f):
    return int(f[:4]) - 2011 - (int(f[5:7]) < 8)


MENORES = {'de', 'del', 'la', 'las', 'los', 'el', 'y', 'e'}


def nombre(t):
    """Como lo escribe la app: los que están enteros en mayúsculas, con solo la inicial."""
    t = limpio(t)
    if t in NOMBRES:
        return NOMBRES[t]
    if any(c.islower() for c in t):
        return t
    def pal(i, w):
        if '.' in w or (len(w) <= 3 and w.lower() not in MENORES) or not re.search('[AEIOUÁÉÍÓÚÄÖÜ]', w):
            return w
        return w.lower() if i and w.lower() in MENORES else w[:1] + w[1:].lower()
    return ' '.join(pal(i, w) for i, w in enumerate(t.split()))


def tarjetas(t):
    """Partidos de la ficha del equipo: [(competición, grupo, fecha, id)]"""
    L = []
    for b in re.split(r'<div class="matches-card active"', t)[1:]:
        sub = limpio(uno(r'matches-card-subtitle">(.*?)</span>', b, 'la jornada en la ficha del equipo'))
        if not sub.startswith('Jornada'):
            continue
        L.append((limpio(uno(r'matches-card-title">(.*?)</h4>', b, 'la competición en la ficha del equipo')),
                  sub.split(' - ', 1)[1] if ' - ' in sub else '',
                  fecha(limpio(uno(r'fa-calendar"></i>(.*?)</span>', b, 'la fecha en la ficha del equipo')))[0],
                  int(uno(r'/matches/view/(\d+)', b, 'el enlace del partido'))))
    return L


def elige(L):
    """La liga de la temporada más nueva; si hay varias competiciones, no la copa, y la que más partidos tenga."""
    if not L:
        return None
    t = max(temporada(x[2]) for x in L)
    g = {}
    for x in L:
        if temporada(x[2]) == t:
            g.setdefault(x[:2], []).append(x)
    k = max(g, key=lambda k: (not re.search(r'copa|torneo|trofeo|amistos', k[0], re.I), len(g[k])))
    return {'t': t, 'titulo': k[0], 'gr': k[1], 'partido': g[k][0][3]}


def partidos(t):
    L = []
    for b in re.split(r'<div class="match-round(?: [^"]*)?">', t)[1:]:
        j = re.search(r'Jornada (\d+)', limpio(uno(r'match-round-matchday[^>]*>(.*?)</span>', b, 'la jornada de un partido')))
        eq = [nombre(x) for x in re.findall(r'match-round-team-name">\s*<span>(.*?)</span>', b, re.S)]
        if not j or len(eq) != 2 or not all(eq):
            continue
        f, h = fecha(limpio(uno(r'info-date">(.*?)</span>', b, 'la fecha de un partido')))
        s = re.search(r'match-round-scoreboard">(.*?)</div>', b, re.S)
        g = [int(x) for x in re.findall(r'<span[^>]*>\s*(\d+)\s*</span>', s[1])] if s else []
        campo = re.search(r'match-round-venue">(.*?)</span>', b, re.S)
        L.append([int(j[1]), f, h, re.sub(r'\s+-\s+', ' · ', limpio(campo[1])) if campo else '', *eq,
                  *(g if len(g) == 2 else [None, None]), int(uno(r'/matches/view/(\d+)', b, 'el enlace de un partido'))])
    return L


def clasificacion(t, gr):
    """Devuelve las filas y, de cada equipo, la dirección de su escudo."""
    for b in re.split(r'<div class="standings-groups"', t)[1:]:
        tit = re.search(r'standings-groups-title">(.*?)</h4>', b, re.S)
        if gr and (not tit or limpio(tit[1]) != gr):
            continue
        cab = [limpio(x) for x in re.findall(r'<th[^>]*>(.*?)</th>', b, re.S)]
        col = {k: i for i, k in enumerate(cab)}
        if not {'J', 'G', 'E', 'P', 'GF', 'GC', 'Pts'} <= set(col):
            raise Error('la clasificación tiene otras columnas: ' + ', '.join(cab))
        C, esc = [], {}
        for r in re.findall(r'<tr>(.*?)</tr>', uno(r'<tbody[^>]*>(.*?)</tbody>', b, 'la clasificación'), re.S):
            d = [limpio(x) for x in re.findall(r'<td[^>]*>(.*?)</td>', r, re.S)]
            if len(d) != len(cab):
                raise Error('una fila de la clasificación no tiene todas las columnas')
            n = nombre(d[1])
            v = {k: int(uno(r'^(-?\d+)', d[i], 'un número en la clasificación')) for k, i in col.items() if k in ('J', 'G', 'E', 'P', 'GF', 'GC', 'Pts')}   # con sanción, los puntos son '9 (-1)'
            C.append([n, v['J'], v['Pts'], v['GF'], v['GC'], v['G'], v['E'], v['P'], v['Pts'] - 3 * v['G'] - v['E']])
            im = re.search(r'<img src="([^"]+)"', r)
            if im:
                esc[n] = html.unescape(im[1])
        return C, esc
    raise Error('no aparece la clasificación del ' + (gr or 'grupo único'))


def lee_liga(url, gr):
    """La competición entera: la clasificación de una página y los partidos de las que haga falta."""
    fin, t = pagina(url)
    if '/competition/view/' not in fin:
        raise Error('la competición ya no es pública: ' + fin)
    C, esc = clasificacion(t, gr)
    ses = dict(re.findall(r"'(tokenName|tokenHash)':\s*'([^']+)'", t))
    cid = uno(r'/competition/view/(\d+)', fin, 'el número de la competición')
    num = ''
    if gr:
        op = uno(r'<select name="groups-matches-filter"(.*?)</select>', t, 'el filtro de grupos')
        num = next((v for v, n in re.findall(r'<option value="(\d+)"[^>]*>(.*?)</option>', op, re.S) if limpio(n) == gr), None)
        if num is None:
            raise Error('no está el ' + gr + ' en el filtro de grupos')
    M, total = {}, None
    for p in range(1, 41):
        _, r = pagina(f'{WEB}/competition/refreshMatchesListAjax/{cid}', {
            ses.get('tokenName', ''): ses.get('tokenHash', ''), 'groupsFilter': num, 'orderFilter': 0, 'dateFilter': '',
            'statusFilter': '', 'venueFilter': '', 'page': p})
        try:
            r = json.loads(r)['matchesContent']
        except (ValueError, KeyError, TypeError):
            raise Error('la lista de partidos no llega como antes')
        n = re.search(r'Mostrando (\d+) a (\d+) de (\d+)', limpio(r))
        L = partidos(r)
        M.update({m[8]: m for m in L})
        if not n:            # con pocos partidos no hay páginas
            break
        total = int(n[3])
        if int(n[2]) >= total:
            break
    if total and len(M) < total * .9:   # la final y similares no llevan número de jornada
        raise Error(f'solo se han leído {len(M)} de {total} partidos')
    return cid, sorted(M.values(), key=lambda m: (m[0], m[1], m[2], m[8])), C, esc


# ---------- lo que no se puede perder ----------
def nube(ruta):
    return json.loads(baja(f'{NUBE}/{ruta}.json')[1])


def claves(M, viejos, ant, lee=nube):
    """Lo apuntado en la app (goles, crónica, fotos) va por la fecha del partido. Si la web cambia la fecha de uno que ya
    tiene algo apuntado, se conserva la clave de antes. ant: {id: fechas que ha tenido}, se actualiza aquí."""
    ya = {tuple(m[i] for i in (0, 4, 5)): m for m in viejos}
    mios = sorted((m for m in M if ME in m[4:6]), key=lambda m: (m[1], m[0]))
    hoy = {m[1] for m in mios}
    puestas = set()
    for m in mios:
        v = ya.get((m[0], m[4], m[5]))
        f = ant.pop(str(v[8]), []) if v else []
        f = [x for x in dict.fromkeys(f + ([v[1]] if v else [])) if x != m[1]]
        if f:
            ant[str(m[8])] = f
        k = m[1]
        for a in reversed(f):
            p = lee('inter/partidos/' + a)
            riv = m[5] if m[4] == ME else m[4]
            if p and p.get('estado') != 'previa' and p.get('j') == m[0] and p.get('rival') == riv or \
                    a not in hoy and not lee('inter/partidos/' + m[1]) and lee('inter_cronicas/' + a):
                k = a
                break
        if k in puestas:     # dos partidos el mismo día: como claveN() en la app, el segundo suma 20 al mes
            k = f'{k[:5]}{int(k[5:7]) + 20:02d}{k[7:]}'
        puestas.add(k)
        del m[9:]
        if k != m[1]:
            m.append(k)


def escudo(url):
    """120 px sobre blanco, como los que lleva la app, dentro del propio JSON para que se vean sin cobertura."""
    from PIL import Image
    im = Image.open(io.BytesIO(baja(url)[1])).convert('RGBA')
    im.thumbnail((120, 120), Image.LANCZOS)
    f = Image.new('RGB', (120, 120), 'white')
    f.paste(im, ((120 - im.width) // 2, (120 - im.height) // 2), im)
    o = io.BytesIO()
    f.save(o, 'WEBP', quality=82)
    return 'data:image/webp;base64,' + base64.b64encode(o.getvalue()).decode()


def escudos(liga, urls, est):
    de = est.setdefault('escudos', {})
    for n, u in urls.items():
        if n in NOMBRES.values() or de.get(n) == u:
            continue
        if '/crests/ft_crest_' in u:   # el genérico de la web: la app pone las iniciales
            continue
        try:
            liga['esc'][n] = escudo(u)
            de[n] = u
        except Exception as e:         # un escudo no puede parar los resultados: se prueba otra vez en la próxima
            print(f'::warning::Escudo de {n}: {e}')


def comprueba(s, vieja, ahora):
    M, C = s['m'], s['c']
    if len(C) < 4 or ME not in [c[0] for c in C]:
        raise Error('el Inter no está en la clasificación')
    if vieja and len(M) < len(vieja['m']) * .7:
        raise Error(f"antes había {len(vieja['m'])} partidos y ahora {len(M)}")
    if vieja and vieja['c'] and sum(c[1] for c in C) < sum(c[1] for c in vieja['c']) * .7:
        raise Error('la clasificación ha perdido partidos')
    for m in M:   # un marcador antes de que haya acabado el partido no es el resultado
        fin = datetime.fromisoformat(f'{m[1]}T{m[2]}').replace(tzinfo=MADRID) + timedelta(minutes=60)
        if m[6] is not None and ahora < fin:
            m[6] = m[7] = None


def division(t):
    m = re.search(r'(primera|segunda|tercera|cuarta|quinta)\s+divisi[oó]n', t, re.I)
    return m[1].capitalize() + ' División' if m else nombre(re.sub(r'\s*\d\d/\d\d\s*', ' ', t))


def actualiza(liga, est, ahora):
    temps = {s['t']: s for s in liga['temps']}
    e = elige(tarjetas(pagina(f'{WEB}/team/view/{EQUIPO}')[1]))
    ult = temps[max(temps)] if temps else None
    if e and (not ult or e['t'] >= ult['t']):
        ident = f"{e['t']}|{e['titulo']}|{e['gr']}"
        if est.get('ident') != ident:
            t = pagina(f"{WEB}/matches/view/{e['partido']}")[1]
            est.update(ident=ident, url=uno(r'(https://juegosmunicipales\.lasrozas\.es/es/competition/view/[\w-]+)', t, 'la competición de un partido'))
            print('Liga:', e['titulo'], e['gr'], est['url'])
        s = {'t': e['t'], 'div': division(e['titulo']), 'gr': e['gr'], 'url': est['url']}
    elif ult:   # sin partidos en la ficha (verano): se sigue con la última
        s = {k: ult[k] for k in ('t', 'div', 'gr', 'url')}
    else:
        raise Error('la ficha del Inter no tiene partidos')
    vieja = temps.get(s['t'])
    num = lambda x: (re.search(r'/view/(\d+)', x['url'])[1], x['gr'])
    misma = vieja if vieja and num(vieja) == num(s) else None   # otra fase u otro grupo en la misma temporada no se compara
    try:
        _, s['m'], s['c'], urls = lee_liga(s['url'], s['gr'])
    except Error as x:
        if not e and 'ya no es pública' in str(x):
            print('La temporada ya está cerrada en la web; no hay nada nuevo.')
            return
        raise
    comprueba(s, misma, ahora)
    claves(s['m'], vieja['m'] if vieja else [], est.setdefault('fechas', {}))
    escudos(liga, urls, est)
    temps[s['t']] = s
    liga['temps'] = [temps[t] for t in sorted(temps)]


def main(d):
    def lee(n, x):
        try:
            with open(os.path.join(d, n), encoding='utf-8') as f:
                return json.load(f)
        except FileNotFoundError:
            return x
    liga, est = lee('liga.json', {'v': 1, 'act': '', 'temps': [], 'esc': {}}), lee('estado.json', {})
    antes, ahora = json.dumps(liga, sort_keys=True), datetime.now(timezone.utc)
    actualiza(liga, est, ahora)
    cambia = json.dumps(liga, sort_keys=True) != antes
    if cambia:
        liga['act'] = ahora.strftime('%Y-%m-%dT%H:%M:%SZ')
    for n, o in (('estado.json', est), ('liga.json', liga)):
        with open(os.path.join(d, n + '.tmp'), 'w', encoding='utf-8') as f:
            json.dump(o, f, ensure_ascii=False, separators=(',', ':') if n == 'liga.json' else None, indent=None if n == 'liga.json' else 1)
        os.replace(os.path.join(d, n + '.tmp'), os.path.join(d, n))
    s = liga['temps'][-1]
    print('Cambios publicados.' if cambia else 'Sin cambios.', s['div'], s['gr'], len(s['m']), 'partidos,', sum(m[6] is not None for m in s['m']), 'jugados')


if __name__ == '__main__':
    try:
        main(sys.argv[1])
    except Error as e:
        print(f'::error title=Liga::{e}. Los móviles siguen con los últimos datos buenos.')
        sys.exit(1)
