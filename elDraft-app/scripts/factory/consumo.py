#!/usr/bin/env python3
"""Consumo de tokens de la factory de elDraft, leído de los transcripts locales.

Claude Code guarda cada sesión en ~/.claude/projects/<ruta>/<sesion>.jsonl y los
subagentes que lanzó en <sesion>/subagents/. Este script los resume por agente
para comparar features entre sí y ver si un cambio en los agentes ahorró de
verdad. Solo lee esos archivos; no envía nada a ningún lado.

Uso, desde elDraft-app/:
  python3 scripts/factory/consumo.py                      # últimos 7 días
  python3 scripts/factory/consumo.py --desde 2026-12-01 --hasta 2026-12-05
  python3 scripts/factory/consumo.py --detalle            # una línea por corrida
  python3 scripts/factory/consumo.py --sesion b30dcf6b    # una sola sesión

Cómo leer los números:
- turnos: llamadas a la API. Cada una vuelve a leer el contexto entero.
- caché leída: la suma de esas relecturas. Crece con turnos × tamaño del
  contexto, así que una corrida el doble de larga cuesta mucho más del doble.
  Es lo primero que baja cuando se parten las entregas.
- ctx: tamaño del contexto al empezar y al terminar (miles de tokens).
- >20KB: salidas de herramientas de más de 20 KB (archivos o diffs enteros).
"""

import argparse
import collections
import datetime
import glob
import json
import os
import re

APP = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
RAIZ = os.path.dirname(APP)
GENERICOS = {"general-purpose", "fork", "claude", "Explore", "Plan", ""}


def carpeta_de_proyecto(ruta):
    return os.path.expanduser("~/.claude/projects/" + re.sub(r"[^A-Za-z0-9]", "-", ruta))


def agentes_conocidos():
    nombres = [os.path.basename(p)[:-3] for p in glob.glob(os.path.join(APP, ".claude", "agents", "*.md"))]
    return sorted(nombres, key=len, reverse=True)


def leer(ruta):
    with open(ruta, encoding="utf-8") as f:
        for linea in f:
            try:
                yield json.loads(linea)
            except ValueError:
                continue


def texto(contenido):
    if isinstance(contenido, str):
        return contenido
    partes = []
    for c in contenido or []:
        if not isinstance(c, dict):
            continue
        if c.get("type") == "text":
            partes.append(c.get("text", ""))
        elif c.get("type") == "tool_result":
            partes.append(texto(c.get("content")))
    return "\n".join(partes)


def medir(ruta):
    """Resume un transcript. Un mensaje del modelo ocupa varias líneas (una por
    bloque) que repiten el mismo `usage`: se cuenta una vez por id."""
    uso = {}
    modelos = collections.Counter()
    salidas_grandes = 0
    inicio = None
    primer_pedido = None
    for r in leer(ruta):
        inicio = inicio or r.get("timestamp")
        m = r.get("message") or {}
        if r.get("type") == "user":
            if primer_pedido is None:
                primer_pedido = texto(m.get("content"))
            if isinstance(m.get("content"), list):
                for c in m["content"]:
                    if isinstance(c, dict) and c.get("type") == "tool_result" and len(texto([c])) > 20000:
                        salidas_grandes += 1
        elif r.get("type") == "assistant" and m.get("usage") and m.get("model") != "<synthetic>":
            if m.get("id") not in uso:
                modelos[m.get("model", "?")] += 1
            uso[m.get("id")] = m["usage"]
    turnos = list(uso.values())

    def ctx(u):
        return sum(u.get(k) or 0 for k in ("input_tokens", "cache_creation_input_tokens", "cache_read_input_tokens"))

    return {
        "inicio": inicio or "",
        "turnos": len(turnos),
        "leida": sum(u.get("cache_read_input_tokens") or 0 for u in turnos),
        "escrita": sum(u.get("cache_creation_input_tokens") or 0 for u in turnos),
        "entrada": sum(u.get("input_tokens") or 0 for u in turnos),
        "salida": sum(u.get("output_tokens") or 0 for u in turnos),
        "ctx0": ctx(turnos[0]) if turnos else 0,
        "ctx_max": max((ctx(u) for u in turnos), default=0),
        "modelo": modelos.most_common(1)[0][0] if modelos else "",
        "grandes": salidas_grandes,
        "pedido": primer_pedido or "",
    }


def nombre_del_agente(meta, pedido, conocidos):
    tipo = meta.get("agentType", "")
    if tipo in conocidos:
        return tipo
    m = re.search(r"agents/([a-z\-]+)\.md", pedido)
    if m and m.group(1) in conocidos:
        return m.group(1)
    for fuente in (meta.get("description", ""), pedido[:400]):
        posiciones = [(fuente.find(n), n) for n in conocidos if n in fuente]
        if posiciones:
            return min(posiciones)[1]
    return tipo if tipo not in GENERICOS else "(otro)"


def mil(n):
    return f"{n / 1000:,.0f}K"


def mill(n):
    return f"{n / 1e6:,.1f}M"


def main():
    p = argparse.ArgumentParser(description="Consumo de tokens de la factory de elDraft")
    p.add_argument("--desde", help="AAAA-MM-DD (por defecto, hace 7 días)")
    p.add_argument("--hasta", help="AAAA-MM-DD inclusive")
    p.add_argument("--sesion", help="prefijo del id de una sesión")
    p.add_argument("--detalle", action="store_true", help="una línea por corrida de subagente")
    a = p.parse_args()

    por_defecto = "0000-00-00" if a.sesion else (datetime.date.today() - datetime.timedelta(days=7)).isoformat()
    desde = a.desde or por_defecto
    hasta = (a.hasta or "9999-12-31") + "~"
    conocidos = agentes_conocidos()

    corridas, orquestador = [], collections.Counter()
    for carpeta in {carpeta_de_proyecto(RAIZ), carpeta_de_proyecto(APP)}:
        for ruta in glob.glob(os.path.join(carpeta, "*.jsonl")):
            sesion = os.path.basename(ruta)[:-6]
            if a.sesion and not sesion.startswith(a.sesion):
                continue
            principal = medir(ruta)
            if not (desde <= principal["inicio"] <= hasta):
                continue
            orquestador["sesiones"] += 1
            for k in ("turnos", "leida", "escrita", "entrada", "salida"):
                orquestador[k] += principal[k]
            for sub in glob.glob(os.path.join(carpeta, sesion, "subagents", "*.jsonl")):
                meta_ruta = sub[:-6] + ".meta.json"
                meta = json.load(open(meta_ruta, encoding="utf-8")) if os.path.exists(meta_ruta) else {}
                c = medir(sub)
                c.update(sesion=sesion[:8], meta=meta, agente=nombre_del_agente(meta, c["pedido"], conocidos))
                corridas.append(c)

    if not orquestador["sesiones"]:
        print(f"No hay sesiones entre {desde} y {a.hasta or 'hoy'}.")
        return

    if a.detalle:
        print(f"{'inicio':16} {'sesión':8} {'agente':18} {'modelo':18} {'esf.':6} {'turnos':>6} {'ctx':>11} {'caché leída':>12} {'salida':>8} {'>20KB':>5}")
        for c in sorted(corridas, key=lambda c: c["inicio"]):
            print(f"{c['inicio'][:16]:16} {c['sesion']:8} {c['agente']:18} {c['modelo'][:18]:18} "
                  f"{c['meta'].get('effort', ''):6} {c['turnos']:6} {mil(c['ctx0']) + '→' + mil(c['ctx_max']):>11} "
                  f"{mill(c['leida']):>12} {mil(c['salida']):>8} {c['grandes']:5}")
        print()

    por_agente = collections.defaultdict(lambda: collections.Counter())
    for c in corridas:
        g = por_agente[c["agente"]]
        g["corridas"] += 1
        for k in ("turnos", "leida", "escrita", "salida", "grandes"):
            g[k] += c[k]
        g["ctx_max"] = max(g["ctx_max"], c["ctx_max"])

    total_sub = sum(g["leida"] for g in por_agente.values())
    total = total_sub + orquestador["leida"]
    print(f"Entre {desde} y {a.hasta or 'hoy'}: {orquestador['sesiones']} sesiones, {len(corridas)} corridas de subagentes.\n")
    print(f"{'agente':18} {'corridas':>8} {'turnos':>7} {'turnos/corr.':>12} {'ctx máx':>8} {'caché leída':>12} {'%':>4} {'escrita':>8} {'salida':>8} {'>20KB':>6}")
    filas = sorted(por_agente.items(), key=lambda kv: -kv[1]["leida"])
    filas.append(("(orquestador)", collections.Counter(corridas=orquestador["sesiones"], **{k: orquestador[k] for k in ("turnos", "leida", "escrita", "salida")})))
    for nombre, g in filas:
        print(f"{nombre:18} {g['corridas']:8} {g['turnos']:7} {g['turnos'] / max(g['corridas'], 1):12.0f} "
              f"{mil(g['ctx_max']) if g['ctx_max'] else '':>8} {mill(g['leida']):>12} {100 * g['leida'] / max(total, 1):4.0f} "
              f"{mill(g['escrita']):>8} {mil(g['salida']):>8} {g['grandes'] if g['grandes'] else '':>6}")
    print(f"\nTotal: caché leída {mill(total)} (subagentes {100 * total_sub / max(total, 1):.0f} %).")


if __name__ == "__main__":
    main()
