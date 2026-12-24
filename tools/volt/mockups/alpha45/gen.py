#!/usr/bin/env python3
"""Génère les maquettes Alpha 4.5 (HTML statique, rendu ensuite en PNG). Données : campagne 4 (b81e5a20)."""
import sys

OUT = sys.argv[1]

def svg(path, size=22, fill="currentColor", vb=24):
    return f'<svg width="{size}" height="{size}" viewBox="0 0 {vb} {vb}" fill="{fill}">{path}</svg>'

BOLT = '<path d="M13 2 4 14h6l-1 8 9-12h-6z"/>'
FLAG = '<path d="M5 3h2v18H5zM8 4h11l-2.5 4L19 12H8z"/>'
CAR = '<path d="M5 11l1.6-4.5A2 2 0 0 1 8.5 5h7a2 2 0 0 1 1.9 1.5L19 11v7h-2v-2H7v2H5zm2.2 0h9.6l-1.1-3.5H8.3zM7.5 14a1.2 1.2 0 1 0 0-.1zm9 0a1.2 1.2 0 1 0 0-.1z"/>'
SEARCH = '<path d="M10 3a7 7 0 0 1 5.6 11.2l5 5-1.4 1.4-5-5A7 7 0 1 1 10 3zm0 2a5 5 0 1 0 0 10 5 5 0 0 0 0-10z"/>'
CLOSE = '<path d="M6.4 5 12 10.6 17.6 5 19 6.4 13.4 12l5.6 5.6-1.4 1.4L12 13.4 6.4 19 5 17.6 10.6 12 5 6.4z"/>'
HOME = '<path d="M12 3l9 8h-3v9h-5v-6h-2v6H6v-9H3z"/>'
WORK = '<path d="M9 4h6v2h5v13H4V6h5zm2 0v2h2V4z"/>'
STAR = '<path d="M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z"/>'
GRID = '<path d="M4 4h7v7H4zm9 0h7v7h-7zM4 13h7v7H4zm9 0h7v7h-7z"/>'
LAYERS = '<path d="M12 3l9 5-9 5-9-5zm-7 9.5 7 3.9 7-3.9 2 1.1-9 5-9-5z"/>'
LOCATE = '<path d="M11 2h2v3.1A7 7 0 0 1 18.9 11H22v2h-3.1A7 7 0 0 1 13 18.9V22h-2v-3.1A7 7 0 0 1 5.1 13H2v-2h3.1A7 7 0 0 1 11 5.1zm1 5a5 5 0 1 0 0 10 5 5 0 0 0 0-10zm0 3a2 2 0 1 1 0 4 2 2 0 0 1 0-4z"/>'
BATT = '<path d="M7 5h3V3h4v2h3v16H7zm2 2v12h6V7z"/>'
CLOCK = '<path d="M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20zm0 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16zm-1 3h2v5l4 2-1 1.7-5-2.7z"/>'
MUTE = '<path d="M4 9h4l5-4v14l-5-4H4zm12.5 0L18 10.5 19.5 9 21 10.5 19.5 12l1.5 1.5L19.5 15 18 13.5 16.5 15 15 13.5 16.5 12 15 10.5z"/>'
ROUTE = '<path d="M6 3a3 3 0 0 1 1 5.8V15a3 3 0 0 0 6 0V9a5 5 0 0 1 10 0v.2a3 3 0 1 1-2 0V9a3 3 0 0 0-6 0v6a5 5 0 0 1-10 0V8.8A3 3 0 0 1 6 3z"/>'
EDIT = '<path d="M4 17.2V20h2.8l8.3-8.3-2.8-2.8zM19.7 7a1 1 0 0 0 0-1.4L18.4 4.3a1 1 0 0 0-1.4 0l-1.3 1.3 2.8 2.8z"/>'
SWAP = '<path d="M7 4 3 8h3v7h2V8h3zm10 16 4-4h-3V9h-2v7h-3z"/>'
TUNE = '<path d="M3 6h10v2H3zm14 0h4v2h-4v2h-2V4h2zM3 16h4v2H3zm8 0h10v2H11v2H9v-6h2z"/>'

def mk(kind, label=""):
    if kind == "dep":
        return '<div class="mk dep"></div>'
    if kind == "chg":
        return f'<div class="mk chg">{svg(BOLT, 16)}</div>'
    if kind == "user":
        return f'<div class="mk chg user">{label}</div>'
    return f'<div class="mk arr">{svg(FLAG, 16)}</div>'

def step(kind, name, meta, soc, socsub="", extra=""):
    s = f'<div class="soc">{soc}<small>{socsub}</small></div>' if soc else ""
    return f'<div class="step">{mk(kind)}<div class="main"><div class="name">{name}</div><div class="meta">{meta}</div>{extra}</div>{s}</div>'

def mapbtns(theme, top=None, right=12, locate_y=None, layers=True, zoom=True):
    h = ""
    if layers:
        h += f'<div class="mapbtn" style="left:12px;top:40px">{svg(LAYERS)}</div>'
    if zoom and top is not None:
        h += f'<div class="mapbtn" style="right:{right}px;top:{top}px">{svg("<path d=\'M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6z\'/>")}</div>'
        h += f'<div class="mapbtn" style="right:{right}px;top:{top+56}px">{svg("<path d=\'M5 11h14v2H5z\'/>")}</div>'
    if locate_y is not None:
        h += f'<div class="mapbtn" style="right:{right}px;top:{locate_y}px">{svg(LOCATE)}</div>'
    return h

def frame(theme, bg, body, cap, sub, scale=1.0, land=False, bgpos="top center", bgsize="cover", bgstyle=""):
    cls = "frame land" if land else "frame"
    bgdiv = f'<div class="bg" style="background-image:url(bg/{bg});transform:scale({scale});background-position:{bgpos};background-size:{bgsize};{bgstyle}"></div>' if bg else ""
    return (f'<div class="scene"><div class="cap">{cap}<small>{sub}</small></div>'
            f'<div class="{cls} {theme}">{bgdiv}{body}<div class="note">MAQUETTE · pas un rendu de l’app</div></div></div>')

S = []

# ---------- 1. Accueil jour / nuit ----------
def home(theme, bg, scale, cap, sub, bgstyle=""):
    body = mapbtns(theme, top=470, locate_y=600) if bg == "darkhome.png" else ""
    body += '<div class="attr" style="bottom:258px">© OpenStreetMap · Organic Maps</div>'
    body += ('<div class="sheet" style="height:246px"><div class="handle"></div>'
             f'<div class="row" style="gap:10px"><div class="search" style="flex:1">{svg(SEARCH)}<span>Où allez-vous ?</span></div>'
             f'<div class="icon-btn" style="background:var(--chip);color:var(--on)" title="Plus">{svg(GRID)}</div></div>'
             f'<div class="row" style="gap:8px;margin-top:12px">'
             f'<div class="chip">{svg(HOME,20)}Domicile</div><div class="chip">{svg(WORK,20)}Travail</div><div class="chip">{svg(STAR,20)}Mes lieux</div></div>'
             f'<div class="div" style="margin-top:14px"></div>'
             f'<div class="row" style="gap:10px;min-height:56px">{svg(CAR,22)}<div class="t-body">Peugeot e-208<span class="t-sec"> · 80 % estimé, il y a 3 min</span></div><div class="sp"></div><span style="color:var(--brand);font-weight:600;font-size:15px">Modifier</span></div>'
             '</div>')
    S.append(frame(theme, bg, body, cap, sub, scale, bgstyle=bgstyle))

home("day", "home.png", 1.0, "1. Accueil, jour", "Fond : capture 29 campagne 4 (émulateur, b81e5a20). Recherche + 3 raccourcis entiers + véhicule actif.")
home("night", "darkhome.png", 1.0, "2. Accueil, nuit", "Fond : recadrage agrandi de la carte nuit (capture 63 campagne 3). Surfaces #131C2A, texte #F2F6FB.")

# ---------- 3. Recherche + clavier ----------
def search_scene(theme):
    body = '<div style="position:absolute;inset:0;background:var(--bg)"></div>'
    body += ('<div class="sheet" style="top:24px;border-radius:0;box-shadow:none"><div class="handle"></div>'
             f'<div class="search" style="color:var(--on)">{svg(SEARCH)}<span>amiens</span><div class="sp"></div>{svg(CLOSE,20)}</div>'
             '<div style="margin-top:6px">')
    rows = [("Amiens", "Commune · Somme (80) · 31 km"), ("Gare d’Amiens", "Gare · Amiens (80000) · 32 km"),
            ("Rue d’Amiens", "Rue · Abbeville (80100) · 14 km"), ("Amiens — Glisy", "Aéroport · Glisy (80440) · 38 km")]
    for n, m in rows:
        body += f'<div class="res"><div class="pin">{svg(FLAG,18)}</div><div><div class="t-body strong">{n}</div><div class="t-sec">{m}</div></div></div>'
    body += '</div></div><div class="kbd">clavier système</div>'
    S.append(frame(theme, None, body, "3. Recherche « amiens » + clavier", "Résultats FICTIFS (exemple de mise en forme). Homonymes distingués par type, commune, code postal, distance. Entrée garde la liste ; Retour ferme d’abord le clavier."))

search_scene("day")

# ---------- Préparation : composants ----------
def prep_head(dest, total, dist, line2, line3, close=True):
    return (f'<div class="row"><div class="t-dest">{dest}</div><div class="sp"></div>'
            f'<div class="veh" style="height:40px;padding:0 10px">{svg(CAR,18)}▾</div>'
            f'<div class="icon-btn">{svg(SWAP,20)}</div><div class="icon-btn">{svg(TUNE,20)}</div><div class="icon-btn">{svg(CLOSE,20)}</div></div>'
            f'<div class="row" style="gap:8px;align-items:baseline"><span class="t-total">{total}</span><span class="t-body" style="color:var(--on2)">{dist}</span></div>'
            f'<div class="t-body">{line2}</div><div class="t-body">{line3}</div>')

def startbar(veh="e-208 · départ 95 %", label="Démarrer"):
    return f'<div class="bar"><div class="veh">{svg(CAR,18)}{veh}</div><div class="btn">{label}</div></div>'

# 4. Amiens 50 %, direction A, replié
def amiens50(theme, bg, scale, cap, sub):
    body = ""
    body += '<div class="attr" style="bottom:328px">© OpenStreetMap · Organic Maps</div>'
    body += ('<div class="sheet" style="height:316px"><div class="handle"></div>'
             + prep_head("Amiens", "54 min", "59 km", "Arrivée 05:30 · aucune recharge", '<b>27 %</b> à destination</div><div class="t-sec">Énergie ≈ 2,13 € · Péages inconnus')
             + '<div class="div" style="margin-top:10px"></div>'
             + f'<div class="row" style="min-height:48px;gap:8px"><span class="t-sec">2 itinéraires</span><span class="tag">Sans péage · +8 min</span><div class="sp"></div><span style="color:var(--brand);font-weight:600;font-size:15px">Comparer</span></div>'
             + startbar("e-208 · départ 50 %") + '</div>')
    S.append(frame(theme, bg, body, cap, sub, scale))

amiens50("day", "amiens.png", 1.0, "4. Préparation sans arrêt (Amiens 50 %), direction A", "Données campagne 4 B1 (54 min, 59 km, 27 %, 2,13 €). Variante touchable sur la carte et via « Comparer ».")
amiens50("night", "dark.png", 1.12, "5. Même écran, nuit", "Fond : capture 63 campagne 3 (nuit, Amiens), agrandi ×1,12 pour dégager le volet.")

# 6/7. Amiens 30 % : A et B
def amiens30_A(theme):
    body = ""
    body += '<div class="attr" style="bottom:404px">© OpenStreetMap · Organic Maps</div>'
    body += ('<div class="sheet" style="height:392px"><div class="handle"></div>'
             + prep_head("Amiens", "1 h 05", "61 km", "Arrivée 05:44 · 1 recharge (9 min)", '<b>16 %</b> à destination</div><div class="t-sec">Énergie ≈ 2,19 € · Péages inconnus')
             + '<div class="div" style="margin-top:8px"></div>'
             + step("chg", "Izivia Fast · McDonald’s Ville-le-Marclet", "Prochain arrêt · 32 km · arr. 05:12 · 9 min", "20 %", "à l’arrivée")
             + '<div class="div"></div>'
             + f'<div class="row" style="min-height:44px;gap:8px"><span class="t-sec">Sans recharge : 13 % à l’arrivée, sous votre réserve (15 %)</span></div>'
             + startbar("e-208 · départ 30 %") + '</div>')
    S.append(frame(theme, "amiens.png", body, "6. Amiens 30 %, direction A (retenue)", "Données campagne 4 B1. L’option sans recharge n’est plus « Fastest » : motif affiché, pas de carte cliquable sans effet. Fond = tracé Amiens (capture 01b), le tracé exact du 30 % passe par Ville-le-Marclet.", 1.0))

def amiens30_B(theme):
    body = ""
    body += ('<div class="sheet" style="height:512px"><div class="handle"></div>'
             + prep_head("Amiens", "1 h 05", "61 km", "Arrivée 05:44 · 1 recharge (9 min)", '<b>16 %</b> à destination')
             + '<div class="t-label" style="margin-top:10px">Itinéraires</div>'
             + f'<div class="opt sel"><div class="ck"></div><div style="flex:1"><div class="t-body strong">1 h 05 · 1 recharge</div><div class="t-sec">61 km · ≈ 2,19 € · péages inconnus</div></div><span class="tag blue">Affiché</span></div>'
             + f'<div class="opt off"><div class="ck"></div><div style="flex:1"><div class="t-body strong">1 h 02 · sans recharge</div><div class="t-sec">52 km · arrivée 13 % : sous votre réserve de 15 %</div></div><span class="tag amber">Réserve</span></div>'
             + step("chg", "Izivia Fast · McDonald’s Ville-le-Marclet", "32 km · arr. 05:12 · 9 min", "20 %", "à l’arrivée")
             + startbar("e-208 · départ 30 %") + '</div>')
    S.append(frame(theme, "amiens.png", body, "7. Amiens 30 %, direction B (écartée)", "Comparaison visible d’emblée : 512 dp de volet, ~360 dp de carte utile. Lecture plus lente de la décision principale.", 1.0))

amiens30_A("day")
amiens30_B("day")

# 8-11. Royan
ROYAN_HEAD = lambda: prep_head("Royan", "10 h 14", "697 km", "Arrivée 15:15 · 5 recharges (2 h 42)", '<b>16 %</b> à destination</div><div class="t-sec">Énergie ≈ 70 € · Péages inconnus')

def royanA(theme, bg, scale, cap, sub):
    body = ""
    body += '<div class="attr" style="bottom:374px">© OpenStreetMap · Organic Maps</div>'
    body += ('<div class="sheet" style="height:362px"><div class="handle"></div>' + ROYAN_HEAD()
             + '<div class="div" style="margin-top:8px"></div>'
             + step("chg", "Lidl", "1er arrêt sur 5 · 161 km · arr. 06:46 · 56 min", "15 %", "à l’arrivée")
             + '<div class="div"></div>' + startbar() + '</div>')
    S.append(frame(theme, bg, body, cap, sub, scale))

royanA("day", "royan.png", 1.08, "8. Royan 95 %, direction A, replié", "Données campagne 4 B2 (après vérification des statuts). Ligne d’étape = seul prochain objectif. Fond capture 13, agrandi ×1,08.")

def royan_mid(theme):
    body = ('<div class="sheet" style="top:250px"><div class="handle"></div>' + ROYAN_HEAD()
            + '<div class="t-label" style="margin-top:12px">2 itinéraires, recharges comprises</div>'
            + '<div class="opt sel"><div class="ck"></div><div style="flex:1"><div class="t-body strong">10 h 14 · 5 recharges</div><div class="t-sec">697 km · avec péage · ≈ 70 €</div></div><span class="tag blue">Affiché</span></div>'
            + '<div class="opt"><div class="ck"></div><div style="flex:1"><div class="t-body strong">Sans péage · +24 min</div><div class="t-sec">664 km · +1 recharge · −3,20 €</div></div></div>'
            + '<div class="t-sec" style="margin:4px 0 0">Écarts FICTIFS : la variante sans péage n’a pas été relevée en campagne 4.</div>'
            + '<div class="div" style="margin-top:8px"></div>'
            + step("chg", "Lidl", "1er arrêt sur 5 · 161 km · arr. 06:46 · 56 min", "15 %", "à l’arrivée")
            + '<div style="position:absolute;left:16px;right:16px;bottom:0">' + startbar() + '</div></div>')
    body = '<div class="bg" style="background-image:url(bg/royan.png)"></div>' + body
    S.append(frame(theme, None, body, "9. Royan, intermédiaire", "Lignes pleine largeur, sélection par contour + pastille + « Affiché » (lu par TalkBack). Aucune variante cachée derrière un glissement."))

def royan_full(theme):
    rows = [("dep", "Départ · Ma position", "05:01 · estimé ±5 points", "95 %", ""),
            ("chg", "Lidl", "161 km · 06:46 → 07:42 · 56 min · ≈ 17,46 €", "15 → 90 %", ""),
            ("chg", "Relais la Dentelle d’Alençon", "286 km · 08:53 → 09:08 · 15 min · ≈ 8,36 €", "14 → 42 %", ""),
            ("chg", "Tesla — Le Mans", "à capturer", "10 → 79 %", ""),
            ("chg", "e-Vadea Vivy", "446 km · 11:13 → 11:38 · 25 min · ≈ 14,63 €", "13 → 62 %", ""),
            ("chg", "Ionity Portes d’Angers Sud", "575 km · 13:27 → 13:56 · 29 min · ≈ 17,05 €", "11 → 68 %", ""),
            ("arr", "Royan", "arr. 15:15", "16 %", "")]
    tl = '<div class="rail">' + "".join(step(*r) for r in rows) + '</div>'
    body = ('<div style="position:absolute;inset:0;background:var(--surf)"></div><div class="sheet" style="top:24px;border-radius:0;box-shadow:none">'
            + f'<div class="row"><div class="t-dest">Royan · 10 h 14</div><div class="sp"></div><div class="icon-btn" style="color:var(--brand)">{svg(EDIT,20)}</div><div class="icon-btn">{svg(CLOSE,20)}</div></div>'
            + '<div class="t-sec">697 km · arrivée 15:15 · 5 recharges (2 h 42)</div><div class="div" style="margin-top:8px"></div>'
            + tl
            + '<div class="div"></div><div style="padding:8px 0"><div style="color:var(--brand);font-weight:600;min-height:28px">Coûts et détails</div><div class="t-sec">Énergie ≈ 70 € · Péages inconnus</div></div>'
            + '<div style="position:absolute;left:16px;right:16px;bottom:0">' + startbar() + '</div></div>')
    S.append(frame(theme, None, body, "10. Royan, déplié : une seule chronologie", "Départ, recharges, arrivée dans le même ordre et avec les mêmes repères que la carte. Plus de 2ᵉ liste avec ✕ et poignées : elles passent derrière le crayon (mode édition). Heures de départ des bornes = arrivée + durée (à valider sur la vraie donnée)."))

def royan_B(theme):
    body = ('<div class="sheet" style="top:330px"><div class="handle"></div>' + ROYAN_HEAD()
            + '<div class="row" style="gap:8px;margin-top:10px;overflow:hidden">'
            + '<div class="opt sel" style="min-width:180px;display:block"><div class="t-sec">Affiché</div><div class="t-body strong">10 h 14</div><div class="t-sec">5 recharges · ≈ 70 €</div></div>'
            + '<div class="opt" style="min-width:180px;display:block"><div class="t-sec">Sans péage</div><div class="t-body strong">10 h 38</div><div class="t-sec">6 recharges · ≈ 67 €</div></div></div>'
            + '<div style="position:absolute;left:16px;right:16px;bottom:0">' + startbar() + '</div></div>')
    body = '<div class="bg" style="background-image:url(bg/royan.png)"></div>' + body
    S.append(frame(theme, None, body, "11. Royan, direction B", "Cartes côte à côte : la 3ᵉ sort de l’écran à 412 dp, écarts illisibles à 360 dp. Valeurs de la 2ᵉ carte FICTIVES."))

royan_mid("day"); royan_full("day"); royan_B("day")

# 12. Fiche borne (détail à l'arrêt)
def station(theme):
    body = ('<div style="position:absolute;inset:0;background:rgba(0,0,0,.35)"></div><div class="sheet" style="top:300px"><div class="handle"></div>'
            + f'<div class="row">{mk("chg")}<div style="margin-left:12px;flex:1"><div class="t-dest">Relais la Dentelle d’Alençon</div><div class="t-sec">TotalEnergies · arrêt 2 sur 5 · proposé par VoltNav</div></div></div>'
            + '<div class="t-body" style="margin-top:12px"><b>14 % → 42 %</b> · 15 min · arr. 08:53</div>'
            + '<div class="socbar"><i style="left:14%;width:28%"></i></div>'
            + '<div class="div" style="margin-top:14px"></div>'
            + '<div class="row" style="min-height:48px"><span class="t-sec" style="width:120px">Puissance</span><span class="t-body">Borne 175 kW · votre voiture 99 kW max</span></div>'
            + '<div class="row" style="min-height:48px"><span class="t-sec" style="width:120px">Disponibilité</span><span class="t-body">Inconnue <span class="t-sec">· dernier signalement il y a 1 h (QualiCharge), trop ancien</span></span></div>'
            + '<div class="row" style="min-height:48px"><span class="t-sec" style="width:120px">Prix</span><span class="t-body">≈ 8,36 € <span class="t-sec">· estimé, non mesuré</span></span></div>'
            + '<div class="row" style="min-height:48px"><span class="t-sec" style="width:120px">Connecteur</span><span class="t-body">CCS Combo 2</span></div>'
            + '<div class="row" style="gap:10px;margin-top:10px"><div class="btn ghost" style="flex:1">Remplacer</div><div class="btn ghost" style="flex:1">Éviter cette borne</div></div>'
            + '</div>')
    body = '<div class="bg" style="background-image:url(bg/royan.png)"></div>' + body
    S.append(frame(theme, None, body, "12. Fiche d’une borne du plan", "Données campagne 4 (16-B2). Disponibilité jamais en vert : source + ancienneté. Connecteur supposé (à lire dans la donnée)."))

station("day")

# 13-15. Guidage
def nav(theme, bg, scale, cap, sub, bgpos="top center"):
    body = (f'<div class="man" style="min-height:150px"><div class="arrow">↱</div><div style="min-width:0"><div class="dist">2,4 km</div>'
            f'<div class="road"><span class="shield">D 224 A</span>Place de l’Église</div></div></div>')
    body += mapbtns(theme, top=None, locate_y=560, layers=False) if bg == "darknav.png" else ""
    body += '<div class="mapbtn" style="left:12px;top:192px;border-radius:12px;width:56px;height:56px;flex-direction:column;font-weight:700;font-size:22px;line-height:22px">0<small style="font-size:11px;font-weight:400">km/h</small></div>'
    body += f'<div class="mapbtn" style="right:12px;top:200px">{svg(MUTE)}</div><div class="mapbtn" style="right:12px;top:256px">{svg(ROUTE)}</div>'
    body += '<div class="attr" style="bottom:254px">© OpenStreetMap · Organic Maps</div>'
    body += ('<div class="sheet" style="height:244px"><div class="handle"></div>'
             + '<div class="row" style="gap:12px;align-items:baseline"><span class="t-total" style="font-size:28px">11:17</span><span class="t-body">10 h 33 · 697 km</span></div><div class="t-sec">Arrivée et durée recharges comprises</div>'
             + '<div class="div" style="margin-top:6px"></div>'
             + step("chg", "Izivia Fast · Blangy-sur-Bresle", "Prochaine recharge · dans 52 km · arr. 01:18 · 24 min", "26 %", "à la borne")
             + '<div class="div"></div>'
             + step("arr", "Royan", "Destination", "16 %", "à destination")
             + '</div>')
    S.append(frame(theme, bg, body, cap, sub, scale, bgpos=bgpos))

nav("day", "nav.png", 1.06, "13. Guidage, jour", "Données campagne 3 (capture 17, 50 % saisi). Une seule zone de manœuvre ; borne et destination sur deux lignes nommées : le 26 % n’est jamais à côté de l’heure finale.")
nav("night", "darknav.png", 1.0, "14. Guidage, nuit", "Fond : carte nuit de préparation (pas de capture de guidage de nuit disponible), recadrée.")

# 15. Recharge à la borne
def charging(theme):
    body = ('<div style="position:absolute;inset:0;background:var(--bg)"></div><div class="sheet" style="top:24px;border-radius:0;box-shadow:none;background:var(--bg)">'
            + f'<div class="row" style="min-height:56px"><div class="t-dest">Lidl · arrêt 1 sur 5</div><div class="sp"></div><div class="icon-btn">{svg(CLOSE,20)}</div></div>'
            + '<div style="background:var(--surf);border-radius:18px;padding:16px;margin-top:8px">'
            + '<div class="t-sec">Niveau estimé · ±5 points</div><div class="row" style="align-items:baseline;gap:10px"><span style="font-size:56px;font-weight:700">75 %</span><span class="t-body">cible 90 %</span></div>'
            + '<div class="socbar" style="height:10px"><i style="left:0;width:75%"></i></div>'
            + '<div class="t-sec" style="margin-top:10px">Estimé d’après la puissance de la borne. Comparez au tableau de bord avant de repartir.</div></div>'
            + '<div class="t-label" style="margin-top:20px">Ensuite</div>'
            + step("chg", "Relais la Dentelle d’Alençon", "125 km · 15 min de recharge", "14 %", "à l’arrivée")
            + '<div style="position:absolute;left:16px;right:16px;bottom:30px"><div class="btn">Reprendre le trajet</div><div class="btn ghost" style="margin-top:10px">Saisir le niveau affiché</div></div></div>')
    S.append(frame(theme, None, body, "15. À la borne, stationné", "Valeurs FICTIVES (75 %, cible issue du plan Lidl 90 %). Pas de minuteur : seulement une estimation nommée comme telle."))

charging("night")

def arrival(theme):
    body = ('<div class="sheet" style="height:300px"><div class="handle"></div>'
            + f'<div class="row" style="gap:12px;margin-top:6px">{mk("arr")}<div><div class="t-dest">Vous êtes arrivé à Royan</div><div class="t-sec">15:21 · 697 km · 5 recharges</div></div></div>'
            + '<div class="t-body" style="margin-top:14px">Niveau prévu 16 % · <span class="t-sec">mesuré : non disponible (pas d’OBD2)</span></div>'
            + '<div class="t-sec" style="margin-top:12px">Un avis sur ce trajet ? Facultatif, à l’arrêt.</div>'
            + '<div class="bar"><div class="btn ghost" style="flex:1">Donner un avis</div><div class="btn" style="flex:1">Terminer</div></div></div>')
    S.append(frame(theme, "royan.png", body, "16. Arrivée", "Valeurs d’arrivée FICTIVES. « Terminer » principal, avis facultatif ; « prévu / mesuré » seulement si la mesure existe.", 1.12))

arrival("day")

# 17-18 paysage
def land_prep(theme):
    body = ('<div class="side" style="width:412px;left:44px"><div style="height:24px"></div>'
            + prep_head("Amiens", "54 min", "59 km", "Arrivée 05:30 · aucune recharge", '<b>27 %</b> à destination')
            + '<div class="div" style="margin-top:8px"></div><div class="row" style="min-height:44px;gap:8px"><span class="tag">Sans péage · +8 min</span><div class="sp"></div><span style="color:var(--brand);font-weight:600">Comparer</span></div>'
            + '<div style="position:absolute;left:16px;right:16px;bottom:-14px">' + startbar("e-208 · 50 %") + '</div></div>')
    S.append(frame(theme, "land.png", body, "17. Préparation, paysage 915 × 412", "Panneau latéral (≈ 400 dp ici) seulement si la largeur ≥ 760 dp ; sinon volet bas. Fond : capture 61 campagne 3.", 1.0, land=True))

def land_nav(theme):
    body = ('<div class="bg" style="left:360px;background-image:url(bg/navland_map.png);background-size:cover"></div>'
            + f'<div class="side" style="width:360px;padding:0"><div class="man" style="position:relative;left:0;right:0;top:0;margin:28px 10px 0;"><div class="arrow">↱</div><div style="min-width:0"><div class="dist">2,4 km</div><div class="road"><span class="shield">D 224 A</span>Place de l’Église</div></div></div>'
            + '<div style="position:absolute;left:16px;right:16px;bottom:14px">'
            + '<div class="row" style="gap:12px;align-items:baseline"><span class="t-total" style="font-size:26px">11:14</span><span class="t-body">10 h 07 · 696 km</span></div>'
            + step("chg", "Lidl", "Prochaine recharge · 162 km · arr. 02:52", "16 %", "à la borne")
            + '</div></div>'
            + f'<div class="mapbtn" style="right:12px;top:150px">{svg(MUTE)}</div><div class="mapbtn" style="right:12px;top:330px">{svg(LOCATE)}</div>')
    S.append(frame(theme, None, body, "18. Guidage, paysage", "Données campagne 3 (capture 29). Colonne gauche unique : manœuvre en haut, prochain objectif en bas ; la carte garde toute la largeur restante.", land=True))

land_prep("day"); land_nav("night")

html = '<!doctype html><html lang="fr"><head><meta charset="utf-8"><link rel="stylesheet" href="mock.css"></head><body>' + "\n".join(S) + "</body></html>"
open(OUT, "w").write(html)
print(len(S), "scenes")
