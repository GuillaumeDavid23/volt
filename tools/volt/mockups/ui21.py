#!/usr/bin/env python3
"""Generates the VoltNav 2.1 UX proposal mockups (static HTML, rendered by render_ui21.js).

Mockups only: every value shown is sample data, never measured data.
"""
import sys

I = {
  "search": '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
  "home": '<path d="M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z"/>',
  "work": '<rect x="3" y="7" width="18" height="13" rx="2"/><path d="M8 7V5a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2M3 13h18"/>',
  "bolt": '<path d="M13 2L4 14h7l-1 8 9-12h-7z"/>',
  "clock": '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  "star": '<path d="M12 3l2.8 5.8 6.2.9-4.5 4.4 1.1 6.2L12 17.4 6.4 20.3l1.1-6.2L3 9.7l6.2-.9z"/>',
  "grid": '<rect x="4" y="4" width="6.5" height="6.5" rx="1.6"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.6"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.6"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.6"/>',
  "layers": '<path d="M12 3l9 5-9 5-9-5z"/><path d="M3 13l9 5 9-5"/>',
  "locate": '<path d="M4 11l16-7-7 16-2-7z"/>',
  "plus": '<path d="M12 5v14M5 12h14"/>',
  "minus": '<path d="M5 12h14"/>',
  "chev": '<path d="M9 6l6 6-6 6"/>',
  "back": '<path d="M15 6l-6 6 6 6"/>',
  "parking": '<rect x="4" y="3" width="16" height="18" rx="3"/><path d="M10 17V8h3a3 3 0 0 1 0 6h-3"/>',
  "food": '<path d="M7 3v8M5 3v5a2 2 0 0 0 4 0V3M7 11v10M17 3c-2 2-2 6 0 8v10"/>',
  "download": '<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>',
  "route": '<circle cx="6" cy="19" r="2"/><circle cx="18" cy="5" r="2"/><path d="M8 19h7a3.5 3.5 0 0 0 0-7H9a3.5 3.5 0 0 1 0-7h7"/>',
  "record": '<circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="3"/>',
  "share": '<circle cx="18" cy="5" r="2.5"/><circle cx="6" cy="12" r="2.5"/><circle cx="18" cy="19" r="2.5"/><path d="M8.2 10.8l7.6-4.4M8.2 13.2l7.6 4.4"/>',
  "addpin": '<path d="M12 21s-7-6.5-7-12a7 7 0 0 1 14 0c0 5.5-7 12-7 12z"/><path d="M12 6v6M9 9h6"/>',
  "settings": '<circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1"/>',
  "car": '<path d="M5 15v-4l2-5h10l2 5v4"/><rect x="3" y="11" width="18" height="6" rx="2"/><path d="M7 17v3M17 17v3"/><circle cx="7.5" cy="14" r=".6"/><circle cx="16.5" cy="14" r=".6"/>',
  "volume": '<path d="M4 9h4l5-4v14l-5-4H4z"/><path d="M17 9a4 4 0 0 1 0 6M19.5 6.5a8 8 0 0 1 0 11"/>',
  "eye": '<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
  "eyeoff": '<path d="M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6 0 10 7 10 7a17 17 0 0 1-3.2 3.9M6.6 6.6C3.8 8.4 2 12 2 12s4 7 10 7a9.6 9.6 0 0 0 4.4-1"/>',
  "more": '<circle cx="12" cy="5" r="1.2"/><circle cx="12" cy="12" r="1.2"/><circle cx="12" cy="19" r="1.2"/>',
  "pin": '<path d="M12 21s-7-6.5-7-12a7 7 0 0 1 14 0c0 5.5-7 12-7 12z"/><circle cx="12" cy="9" r="2.5"/>',
  "import": '<path d="M12 15V3M7 8l5-5 5 5M5 14v5a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-5"/>',
  "info": '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.5"/>',
  "turnleft": '<path d="M16 21v-8a4 4 0 0 0-4-4H5"/><path d="M9 4.5L4.5 9 9 13.5"/>',
  "flag": '<path d="M5 21V4M5 4h11l-2 4 2 4H5"/>',
  "x": '<path d="M6 6l12 12M18 6L6 18"/>',
  "warn": '<path d="M12 3l10 18H2z"/><path d="M12 10v5M12 18v.5"/>',
  "list": '<path d="M9 6h11M9 12h11M9 18h11M4 6h.5M4 12h.5M4 18h.5"/>',
  "mountain": '<path d="M3 19l6-10 4 6 3-4 5 8z"/>',
}

def ic(name, size=22, sw=2, cls=""):
  return (f'<svg class="ic {cls}" width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" '
          f'stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round">{I[name]}</svg>')

def map_svg(route=False, nav=False):
  # Stylised sample map, not real cartography.
  roads_minor = ["M-10 300 C80 320 140 280 220 300 S360 330 410 310", "M60 -10 C70 120 40 220 90 360 S120 600 80 860",
                 "M300 -10 C280 150 330 260 300 420 S260 640 320 860", "M-10 620 C100 600 200 650 410 600",
                 "M180 420 L410 470", "M-10 470 L180 420", "M150 300 L170 860"]
  roads_main = ["M-10 160 C120 190 250 140 410 200", "M200 -10 C210 200 180 360 220 520 S250 760 230 860"]
  parks = ["M20 360 C90 340 130 400 110 470 C60 500 10 450 20 360z", "M260 220 C330 200 380 250 370 320 C310 350 250 300 260 220z",
           "M240 640 C300 620 360 660 350 740 C290 760 230 720 240 640z"]
  water = "M-10 540 C80 520 140 580 230 560 S360 520 410 545"
  s = ['<svg class="map" viewBox="0 0 390 844" preserveAspectRatio="xMidYMid slice">',
       '<rect width="390" height="844" class="m-land"/>']
  for p in parks: s.append(f'<path d="{p}" class="m-park"/>')
  s.append(f'<path d="{water}" class="m-water"/>')
  for b in range(26):
    x = (b * 97) % 360 + 10; y = (b * 151) % 780 + 30
    s.append(f'<rect x="{x}" y="{y}" width="{14 + b % 3 * 6}" height="{10 + b % 4 * 4}" rx="2" class="m-bldg"/>')
  for r in roads_minor: s.append(f'<path d="{r}" class="m-minor-case"/><path d="{r}" class="m-minor"/>')
  for r in roads_main: s.append(f'<path d="{r}" class="m-main-case"/><path d="{r}" class="m-main"/>')
  if route or nav:
    rp = "M218 870 C232 760 250 640 220 520 C180 360 210 200 200 -10"
    s.append(f'<path d="{rp}" class="m-route-case"/><path d="{rp}" class="m-route"/>')
  s.append('<text x="232" y="132" class="m-label m-city">Abbeville</text>')
  s.append('<text x="26" y="290" class="m-label">Crécy-en-Ponthieu</text>')
  s.append('<text x="250" y="410" class="m-label m-small">Rue Hurquin</text>')
  s.append('<g transform="translate(305 186)"><rect x="-18" y="-10" width="36" height="20" rx="4" class="m-shield"/>'
           '<text y="5" text-anchor="middle" class="m-shield-t">D 928</text></g>')
  s.append('</svg>')
  return "".join(s)

def car(x, y, heading=0):
  return (f'<div class="car" style="left:{x - 22}px;top:{y - 22}px;transform:rotate({heading}deg)">'
          '<svg width="44" height="44" viewBox="0 0 44 44"><circle cx="22" cy="22" r="20" class="car-halo"/>'
          '<path d="M22 8 L33 33 L22 27 L11 33 Z" class="car-arrow"/></svg></div>')

def status():
  return '<div class="status"><span>9:41</span><span class="sb-r">5G ▮▮▮ 82 %</span></div>'

def sample_tag():
  return '<div class="sample">Maquette · données d\'exemple</div>'

def battery_chip():
  return (f'<div class="fl batt">{ic("bolt", 16)}<div><b>62 %</b> <span class="mut">≈ 210 km</span>'
          '<div class="tiny">OBD2 · il y a 2 min</div></div></div>')

def screen_home():
  return f"""
  {map_svg()}{status()}
  {car(196, 520, -8)}
  {battery_chip()}
  <div class="fl round tr1">{ic("layers")}</div>
  <div class="fl pillv left-cats">
    <div class="pb energy">{ic("bolt")}</div><div class="sep"></div>
    <div class="pb">{ic("parking")}</div><div class="sep"></div><div class="pb">{ic("food")}</div></div>
  <div class="fl round big locate">{ic("locate", 24)}</div>
  <div class="sheet peek">
    <div class="handle"></div>
    <div class="searchrow"><div class="searchbox">{ic("search", 20)}<span>Où allez-vous ?</span></div>
      <div class="iconbtn">{ic("grid", 22)}</div></div>
    <div class="chips">
      <div class="chip">{ic("home", 18)}<div><b>Domicile</b><span>8,4 km</span></div></div>
      <div class="chip">{ic("work", 18)}<div><b>Travail</b><span class="accent">Définir</span></div></div>
      <div class="chip">{ic("bolt", 18, cls="energy")}<div><b>Bornes</b><span>autour</span></div></div>
      <div class="chip">{ic("clock", 18)}<div><b>Amiens</b><span>récent</span></div></div>
    </div>
  </div>{sample_tag()}"""

def screen_sheet():
  recents = [("clock", "Amiens", "Somme · 41 km"), ("clock", "Gare d'Abbeville", "Place de la Gare · 6,2 km"),
             ("bolt", "Station IRVE · Rue de Paris", "Abbeville · 2 points de charge")]
  rows = "".join(f'<div class="row">{ic(i, 20, cls="energy" if i == "bolt" else "")}<div><b>{t}</b><span>{s}</span></div></div>'
                 for i, t, s in recents)
  lists = [("#0EA5E9", "star", "Favoris", "14 lieux"), ("#22C55E", "bolt", "Arrêts recharge", "8 lieux"),
           ("#F59E0B", "food", "Restaurants", "5 lieux"), ("#A855F7", "route", "Parcours", "3 tracés")]
  cards = "".join(f'<div class="lcard"><div class="ltile" style="--c:{c}">{ic(i, 20)}</div><b>{t}</b><span>{s}</span></div>'
                  for c, i, t, s in lists)
  return f"""
  {map_svg()}{status()}<div class="scrim"></div>
  <div class="sheet half">
    <div class="handle"></div>
    <div class="searchrow"><div class="searchbox">{ic("search", 20)}<span>Où allez-vous ?</span></div>
      <div class="iconbtn">{ic("grid", 22)}</div></div>
    <div class="tiles">
      <div class="tile">{ic("home", 24)}<b>Domicile</b><span>8,4 km</span></div>
      <div class="tile">{ic("work", 24)}<b>Travail</b><span class="accent">Définir</span></div>
      <div class="tile">{ic("bolt", 24, cls="energy")}<b>Bornes</b><span>autour de moi</span></div>
      <div class="tile">{ic("plus", 24)}<b>Ajouter</b><span>un raccourci</span></div>
    </div>
    <div class="sec">Récents <span class="link">Effacer</span></div>
    <div class="card">{rows}</div>
    <div class="sec">Mes lieux <span class="link">Tout voir</span></div>
    <div class="lcards">{cards}</div>
  </div>{sample_tag()}"""

def screen_places():
  lists = [("#0EA5E9", "star", "Favoris", "14 lieux · modifiée hier", True),
           ("#22C55E", "bolt", "Arrêts recharge", "8 lieux · Ionity, Tesla, IRVE", True),
           ("#F59E0B", "food", "Restaurants", "5 lieux", False),
           ("#EF4444", "flag", "Vacances 2027", "22 lieux · 1 parcours", False)]
  rows = "".join(
    f'<div class="lrow"><div class="ltile big" style="--c:{c}">{ic(i, 22)}</div><div class="lt"><b>{t}</b><span>{s}</span></div>'
    f'<div class="vis {"on" if v else ""}">{ic("eye" if v else "eyeoff", 20)}</div><div class="mor">{ic("more", 20)}</div></div>'
    for c, i, t, s, v in lists)
  return f"""
  <div class="page">{status()}
    <div class="ptitle"><div class="iconbtn flat">{ic("back", 22)}</div><h1>Mes lieux</h1>
      <div class="iconbtn flat">{ic("search", 22)}</div><div class="iconbtn flat">{ic("more", 22)}</div></div>
    <div class="seg"><div class="on">Listes</div><div>Lieux</div><div>Parcours</div></div>
    <div class="quick">
      <div class="qi">{ic("home", 22)}<b>Domicile</b><span>Rue des Lilas</span></div>
      <div class="qi">{ic("work", 22)}<b>Travail</b><span class="accent">Définir</span></div>
      <div class="qi">{ic("clock", 22)}<b>Historique</b><span>12 recherches</span></div>
    </div>
    <div class="sec">Listes <span class="mut">4</span></div>
    <div class="card">{rows}</div>
    <div class="hint">{ic("info", 16)} L'œil affiche ou masque la liste sur la carte.</div>
    <div class="fab">{ic("plus", 22)}<span>Nouvelle liste</span></div>
  </div>{sample_tag()}"""

def screen_more():
  tools = [("download", "Cartes hors ligne", "2 mises à jour", "badge"), ("car", "Véhicule", "batterie, OBD2", ""),
           ("record", "Enregistrer un parcours", "", ""), ("share", "Partager ma position", "", ""),
           ("addpin", "Ajouter un lieu", "OpenStreetMap", ""), ("settings", "Réglages", "et À propos", "")]
  grid = "".join(f'<div class="gt">{ic(i, 24)}<b>{t}</b><span>{s}</span>{"<i class=badge>2</i>" if b else ""}</div>'
                 for i, t, s, b in tools)
  return f"""
  {map_svg()}{status()}<div class="scrim"></div>
  <div class="sheet more">
    <div class="handle"></div>
    <div class="mhead"><b>Plus</b><div class="iconbtn flat">{ic("x", 22)}</div></div>
    <div class="gridt">{grid}</div>
    <div class="note">{ic("info", 16)} À propos, licences et attributions passent dans Réglages › Système.</div>
  </div>{sample_tag()}"""

def screen_nav():
  return f"""
  {map_svg(nav=True)}{status()}
  {car(224, 560, -4)}
  <div class="fl turn"><div class="tarrow">{ic("turnleft", 44, 2.6)}</div><div><div class="tdist">2,5 km</div>
    <div class="tstreet">Rue Hurquin</div></div></div>
  <div class="fl speed"><b>48</b><span>km/h</span><div class="limit">50</div></div>
  <div class="fl pillv right-nav">
    <div class="pb">{ic("route")}</div><div class="sep"></div><div class="pb">{ic("volume")}</div></div>
  <div class="fl round big locate nav">{ic("locate", 24)}</div>
  <div class="fl round big left-nav energy-b">{ic("bolt", 24)}</div>
  <div class="sheet navp">
    <div class="handle"></div>
    <div class="eta"><div><b>22:57</b><span>Arrivée</span></div><div><b class="accent">1 h 01</b><span>Durée</span></div>
      <div><b>59 km</b><span>Distance</span></div></div>
    <div class="arr">{ic("bolt", 18)}<b>48 %</b>&nbsp;à l'arrivée <span class="mut">· estimation</span></div>
  </div>{sample_tag()}"""

SCREENS = [("01-accueil", "Accueil : carte + volet unique", screen_home),
           ("02-volet", "Volet ouvert : raccourcis, récents, mes lieux", screen_sheet),
           ("03-mes-lieux", "Mes lieux (ex Signets et parcours)", screen_places),
           ("04-plus", "Menu Plus (sans À propos)", screen_more),
           ("05-guidage", "Guidage : commandes réduites", screen_nav)]

CSS = open(__file__.replace("ui21.py", "ui21.css"), encoding="utf-8").read()

def main(out):
  boards = []
  for theme in ("light", "dark"):
    phones = "".join(f'<figure><div class="phone" id="{n}-{theme}">{fn()}</div><figcaption>{c}</figcaption></figure>'
                     for n, c, fn in SCREENS)
    boards.append(f'<section class="board {theme}" id="board-{theme}">{phones}</section>')
  html = f'<!DOCTYPE html><html lang="fr"><head><meta charset="utf-8"><style>{CSS}</style></head><body>{"".join(boards)}</body></html>'
  open(out, "w", encoding="utf-8").write(html)

if __name__ == "__main__":
  main(sys.argv[1])
