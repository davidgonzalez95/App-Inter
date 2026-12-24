"""python liga/pruebas.py · sin conexión"""
import copy, unittest
from datetime import datetime, timezone
import actualiza as a

RIV = ['Maracatón CF', 'West Jamón', 'Bilawal FC']


def fila(j, f, riv, s=None, i=None, casa=True):
    l, v = (a.ME, riv) if casa else (riv, a.ME)
    return [j, f, '18:00', 'La Dehesa · F7 A', l, v, *(s or [None, None]), i or 100 + j]


class Claves(unittest.TestCase):
    def pon(self, M, V, ant, nube):
        a.claves(M, V, ant, lambda r: nube.get(r))
        return [m[9] if len(m) > 9 else m[1] for m in M]

    def test_sin_nada_apuntado_la_clave_es_la_fecha_nueva(self):
        ant = {}
        self.assertEqual(self.pon([fila(9, '2027-01-17', RIV[0])], [fila(9, '2027-01-10', RIV[0])], ant, {}), ['2027-01-17'])
        self.assertEqual(ant, {'109': ['2027-01-10']})

    def test_con_goles_se_conserva_y_dura(self):
        n = {'inter/partidos/2027-01-10': {'estado': 'fin', 'j': 9, 'rival': RIV[0]}}
        ant, M = {}, [fila(9, '2027-01-17', RIV[0])]
        self.assertEqual(self.pon(M, [fila(9, '2027-01-10', RIV[0])], ant, n), ['2027-01-10'])
        M2 = [fila(9, '2027-01-17', RIV[0], [2, 1])]
        self.assertEqual(self.pon(M2, M, ant, n), ['2027-01-10'])

    def test_apuntado_despues_del_cambio_en_un_movil_sin_actualizar(self):
        ant, M = {}, [fila(9, '2027-01-17', RIV[0])]
        self.pon(M, [fila(9, '2027-01-10', RIV[0])], ant, {})
        n = {'inter/partidos/2027-01-10': {'estado': 'fin', 'j': 9, 'rival': RIV[0]}}
        self.assertEqual(self.pon([fila(9, '2027-01-17', RIV[0])], M, ant, n), ['2027-01-10'])

    def test_solo_cronica(self):
        n = {'inter_cronicas/2027-01-10': {'cronica': {'t': 'x'}}}
        self.assertEqual(self.pon([fila(9, '2027-01-17', RIV[0])], [fila(9, '2027-01-10', RIV[0])], {}, n), ['2027-01-10'])

    def test_dos_que_se_cambian_la_fecha(self):
        V = [fila(9, '2027-01-10', RIV[0]), fila(10, '2027-01-17', RIV[1])]
        M = [fila(9, '2027-01-17', RIV[0]), fila(10, '2027-01-10', RIV[1])]
        n = {'inter/partidos/2027-01-10': {'estado': 'fin', 'j': 10, 'rival': RIV[1]}, 'inter_cronicas/2027-01-10': {'cronica': 1}}
        self.assertEqual(self.pon(M, V, {}, n), ['2027-01-17', '2027-01-10'])

    def test_dos_el_mismo_dia(self):
        M = [fila(9, '2027-01-10', RIV[0]), fila(10, '2027-01-10', RIV[1])]
        self.assertEqual(self.pon(M, [], {}, {}), ['2027-01-10', '2027-21-10'])

    def test_partido_con_id_nuevo(self):
        n = {'inter/partidos/2027-01-10': {'estado': 'fin', 'j': 9, 'rival': RIV[0]}}
        self.assertEqual(self.pon([fila(9, '2027-01-17', RIV[0], i=999)], [fila(9, '2027-01-10', RIV[0])], {}, n), ['2027-01-10'])


class Liga(unittest.TestCase):
    def test_elige_la_temporada_nueva_y_no_la_copa(self):
        L = [('F7 SENIOR TERCERA DIVISIÓN 26/27', 'Grupo D', '2027-05-10', 1), ('COPA 27/28', 'Grupo A', '2027-10-02', 2),
             ('COPA 27/28', 'Grupo A', '2027-10-09', 3), ('F7 SENIOR SEGUNDA DIVISIÓN 27/28', 'Grupo B', '2027-10-17', 4)]
        e = a.elige(L)
        self.assertEqual((e['t'], e['gr'], e['partido'], a.division(e['titulo'])), (16, 'Grupo B', 4, 'Segunda División'))

    def test_nombres(self):
        for x, y in [('INTER DE MITENTE', a.ME), ('REAL SUCIEDAD DE LAS ROZAS CF', 'Real Suciedad de las Rozas CF'), ('Coca Juniors', 'Coca Juniors'), ('FC BROTHER', 'FC Brother'), ('PGH', 'PGH')]:
            self.assertEqual(a.nombre(x), y)

    def test_fechas(self):
        self.assertEqual(a.fecha('Domingo, 5 Sep 2027,  9:15'), ('2027-09-05', '09:15'))
        self.assertEqual((a.temporada('2027-07-31'), a.temporada('2027-08-01')), (15, 16))

    def test_marcador_a_medias_no_cuenta(self):
        s = {'m': [fila(9, '2027-01-10', RIV[0], [1, 0])], 'c': [[a.ME, 8]] + [[r, 8] for r in RIV]}
        b = copy.deepcopy(s)
        a.comprueba(s, None, datetime(2027, 1, 10, 17, 30, tzinfo=timezone.utc))
        a.comprueba(b, None, datetime(2027, 1, 10, 18, 30, tzinfo=timezone.utc))
        self.assertEqual((s['m'][0][6:8], b['m'][0][6:8]), ([None, None], [1, 0]))

    def test_si_falta_algo_no_se_publica(self):
        C = [[a.ME, 8]] + [[r, 8] for r in RIV]
        with self.assertRaises(a.Error):
            a.comprueba({'m': [], 'c': C[1:]}, None, datetime.now(timezone.utc))
        with self.assertRaises(a.Error):
            a.comprueba({'m': [fila(1, '2026-10-18', RIV[0])], 'c': C}, {'m': [0] * 90, 'c': C}, datetime.now(timezone.utc))


if __name__ == '__main__':
    unittest.main()
