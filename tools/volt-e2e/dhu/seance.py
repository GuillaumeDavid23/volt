#!/usr/bin/env python3
"""Séance Android Auto sur DHU, 24 étapes de docs/volt/CAR_TESTS.md (« Séance unique après l'audit du 28/12 »).

  seance.py --apk <arm64.apk> --sha256 <empreinte>    la séance, avec le téléphone branché en USB
  seance.py --telephone emulator-5556 --apk <x86_64.apk>   répétition sans DHU, sur un émulateur : le côté téléphone seul
  seance.py --lire <capture.png>  ce que la lecture de texte voit sur une capture

Ne touche que fr.hexoria.volt.debug, qu'elle installe et retire. Ni l'app de Google Play, ni les autres apps, ni la
position du téléphone. À lancer sous WSL. Résultats dans Documents/VoltNav/dhu/<date>/ : RESULTATS.md, captures, journaux.
"""
import argparse
import collections
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys
import threading
import time
from pathlib import Path

ICI = Path(__file__).resolve().parent
E2E = ICI.parent
PKG = "fr.hexoria.volt.debug"
PLAY = "fr.hexoria.volt"
RECEPTEUR = f"{PKG}/fr.hexoria.volt.app.VoltScenarioReceiver"
CARTE = "France_Picardy_Somme"
AMIENS = (49.8941, 2.2958)
# Pour l'étape 22 : « Retirer l'arrêt » n'est proposé qu'à 3 km ou plus de la borne, et Amiens en a une à 2 km.
VILLERS = (49.8677, 2.5170)
ABBEVILLE = "50.1061,1.8340"
CORBIE = "49.9086,2.5106"
E208 = "openev:peugeot/e_208/2024/e_208"
CLIO = "ademe:renault|clio|clio (91ch)|petrol|sp95_e10"
PARTAGE = Path("/mnt/c/Users/Public/voltnav-dhu")
PARTAGE_WIN = "C:\\Users\\Public\\voltnav-dhu"
TELEPHONE = r"maintenant VoltNav sur|Reprendre la navigation|Afficher dans la voiture|trajet pr.par.$"
COUPE = r"(…|\.\.)$"
# Boutons sans texte, relevés sur les captures du 28/12 (1280x720, 800x480, 1920x1080 dont 180 de marge en haut).
ROUE = {"standard": (130, 227), "small": (755, 45), "wide": (1844, 252)}
RETOUR, ITINERAIRES, TABLEAU = (224, 69), (541, 69), (40, 676)
# Le panneau de VoltNav est à gauche : au-delà, ce sont des noms de la carte.
PANNEAU = {"standard": 800, "small": 800, "wide": 1200}


class Absent(Exception):
    """L'écran ne montre pas ce que l'étape attend."""


def profil():
    """Le dossier de l'utilisateur de Windows, vu de WSL."""
    chemin = lance(["cmd.exe", "/c", "echo %USERPROFILE%"], cwd="/mnt/c").stdout.decode("cp850", "replace").strip()
    return Path(lance(["wslpath", "-u", chemin], text=True).stdout.strip())


def sdk_windows():
    return profil() / "AppData/Local/Android/Sdk"


def heure():
    return datetime.datetime.now().strftime("%H:%M:%S")


def lance(commande, delai=60, **k):
    return subprocess.run(commande, capture_output=True, stdin=subprocess.DEVNULL, timeout=delai, check=False, **k)


# ---------------------------------------------------------------- téléphone

class Telephone:
    def __init__(self, serie, adb, args=()):
        self.serie, self.base = serie, [str(adb), *args, "-s", serie]
        self.emulateur = serie.startswith("emulator-")

    def adb(self, *a, delai=60, brut=False):
        if re.search(r"fr\.hexoria\.volt(?!\.(debug|app)\b)", " ".join(a)):
            raise RuntimeError(f"commande refusée, elle vise l'app de Google Play : {a}")
        try:
            r = lance([*self.base, *a], delai)
        except subprocess.TimeoutExpired:
            return b"" if brut else ""
        return r.stdout if brut else (r.stdout + r.stderr).decode(errors="replace").replace("\r", "")

    def sh(self, commande, **k):
        return self.adb("shell", commande, **k)

    def version_play(self):
        """Lecture seule : la preuve, à la fin, que l'app de Google Play n'a pas bougé."""
        r = lance([*self.base, "shell", f"dumpsys package {PLAY} | grep -E 'versionCode|lastUpdateTime|firstInstallTime'"], 30)
        return " ".join(r.stdout.decode(errors="replace").split())

    def branche(self):
        return self.adb("get-state", delai=10).strip() == "device"

    def installee(self):
        return f"package:{PKG}" in self.sh(f"pm list packages {PKG}").split()

    def verrouille(self):
        return "showing=true" in self.sh("dumpsys window policy | grep -m1 -w 'showing=[a-z]*'")

    def devant(self):
        return PKG + "/" in self.sh("dumpsys activity activities | grep -m1 topResumedActivity")

    def musique(self):
        """Nombre de lecteurs en marche, compté sur le téléphone : aucun titre n'en sort."""
        n = self.sh("dumpsys media_session | grep -cE 'state=(PLAYING|3)[,( ]|PlaybackState .state=(PLAYING|3)'").strip()
        return n.isdigit() and int(n) > 0

    def scenario(self, *extras):
        r = self.sh(f"am broadcast -n {RECEPTEUR} " + " ".join(extras))
        m = re.search(r'data="(.*)"', r, re.S)
        return m[1] if m else ""

    def guidage(self):
        try:
            return json.loads(self.scenario("--es ask guidance"))
        except ValueError:
            return {}

    def guide(self):
        return self.guidage().get("state") == "navigating"

    def voiture(self, vehicule=None, niveau=None):
        extras = [f"--es car '{vehicule}'"] if vehicule else []
        return self.scenario(*extras, *([] if niveau is None else [f"--ei level {niveau}"]))

    def trace(self):
        """Les points de l'itinéraire de maintenant."""
        self.scenario("--es ask route")
        return set(self.sh(f"run-as {PKG} cat files/volt_scenario_route.txt").splitlines())

    def ouvre(self):
        self.sh("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "
                f"-n {PKG}/app.organicmaps.DownloadResourcesActivity")

    def itineraire(self, arrivee, nom):
        self.sh(f"am start -a android.intent.action.VIEW -d 'om://route?sll={AMIENS[0]},{AMIENS[1]}&saddr=Amiens"
                f"&dll={arrivee}&daddr={nom}&type=vehicle' {PKG}")

    def vues(self):
        """{identifiant: (x, y)} des vues visibles de l'écran principal, sans attendre qu'il soit immobile."""
        if not self.devant():
            return {}
        trouve, pile = {}, []
        for ligne in self.sh(f"dumpsys activity {PKG}/app.organicmaps.MwmActivity").splitlines():
            m = re.match(r"^(\s*)\S+\{\w+ ([VIG])\S* \S+ (-?\d+),(-?\d+)-(-?\d+),(-?\d+)(?: #\w+ (?:[\w.]+:)?id/(\w+))?", ligne)
            if not m:
                continue
            fond, (x1, y1, x2, y2) = len(m[1]), map(int, m.group(3, 4, 5, 6))
            while pile and pile[-1][0] >= fond:
                pile.pop()
            px, py, vu = pile[-1][1:] if pile else (0, 0, True)
            vu = vu and m[2] == "V" and x2 > x1 and y2 > y1
            pile.append((fond, px + x1, py + y1, vu))
            if m[7] and vu:
                trouve.setdefault(m[7], (px + (x1 + x2) // 2, py + (y1 + y2) // 2))
        return trouve

    def textes(self):
        """[(texte, identifiant, x, y)] par uiautomator, seulement si l'app d'essai est devant."""
        if not self.devant():
            return []
        f = "/data/local/tmp/volt-ui.xml"
        xml = self.sh(f"uiautomator dump {f} >/dev/null 2>&1; cat {f}; rm -f {f}", delai=30)
        out = []
        for noeud in re.findall(r"<node [^>]*>", xml):
            a = dict(re.findall(r' ([\w-]+)="([^"]*)"', noeud))
            b = list(map(int, re.findall(r"\d+", a.get("bounds", ""))))
            if len(b) == 4 and a.get("package") == PKG and b[2] > b[0]:
                out.append((a.get("text") or a.get("content-desc", ""), a.get("resource-id", "").split("/")[-1],
                            (b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
        return out

    def tape(self, x, y):
        if self.devant():
            self.sh(f"input tap {x} {y}")

    def tape_texte(self, motif, delai=20):
        fin = time.time() + delai
        while time.time() < fin:
            for t, _, x, y in self.textes():
                if re.search(motif, t):
                    self.tape(x, y)
                    return True
            time.sleep(1)
        return False

    def tape_vue(self, nom, delai=15):
        fin = time.time() + delai
        while time.time() < fin:
            v = self.vues()
            if nom in v:
                self.tape(*v[nom])
                return True
            time.sleep(1)
        return False


# ---------------------------------------------------------------- écran de la voiture

class Voiture:
    """Le DHU de Google, sans sa souris : tout passe par sa console, le texte est lu sur ses captures."""

    def __init__(self, tel, sortie):
        self.tel, self.sortie, self.proc, self.ecran = tel, sortie, None, "standard"
        copie_outils()

    def ouvre(self, ecran=None, attente=45):
        self.ecran = ecran or self.ecran
        if b"desktop-head-unit" in lance(["tasklist.exe"]).stdout:
            raise Absent("une fenêtre du DHU que je n'ai pas ouverte est déjà là")
        self.tel.adb("forward", "tcp:5277", "tcp:5277")
        journal = self.sortie / "dhu.log"
        debut = journal.stat().st_size if journal.exists() else 0
        dossier = sdk_windows() / "extras/google/auto"
        with open(journal, "ab") as f:
            self.proc = subprocess.Popen([str(dossier / "desktop-head-unit.exe"), "-c", f"{PARTAGE_WIN}\\{self.ecran}.ini"],
                                         cwd=dossier, stdin=subprocess.PIPE, stdout=f, stderr=subprocess.STDOUT)
        fin = time.time() + attente
        while time.time() < fin and self.proc.poll() is None:
            time.sleep(1)
            if b"Verify returned: ok" in journal.read_bytes()[debut:]:
                time.sleep(4)
                return
        raise Absent("le DHU ne se connecte pas au téléphone")

    def ferme(self):
        if self.proc and self.proc.poll() is None:
            self.dit("quit")
            try:
                self.proc.wait(10)
            except subprocess.TimeoutExpired:
                self.proc.kill()  # la mienne seulement
                self.proc.wait(10)
        self.proc = None

    def dit(self, commande):
        if not self.proc or self.proc.poll() is not None:
            raise Absent("la fenêtre du DHU est fermée")
        self.proc.stdin.write((commande + "\n").encode())
        self.proc.stdin.flush()

    def tape(self, x, y, pause=2.0):
        self.dit(f"tap {int(x)} {int(y)}")
        time.sleep(pause)

    def capture(self, nom="regard"):
        cible = PARTAGE / "vue.png"
        cible.unlink(missing_ok=True)
        self.dit(f"screenshot {PARTAGE_WIN}\\vue.png")
        taille = -1
        for _ in range(40):
            time.sleep(0.25)
            t = cible.stat().st_size if cible.exists() else -1
            if t > 0 and t == taille:
                break
            taille = t
        else:
            raise Absent("pas de capture du DHU")
        dest = self.sortie / f"{nom}.png"
        dest.write_bytes(cible.read_bytes())
        return dest

    def lit(self, nom="regard"):
        return lire(self.capture(nom))

    def gauche(self, nom="regard"):
        """Les textes du panneau de VoltNav."""
        return [t for t, x, _ in self.lit(nom) if x < PANNEAU[self.ecran]]

    def cherche(self, motif, delai=15, panneau=False, nom="regard"):
        """(texte, x, y) dès que le motif est à l'écran."""
        fin = time.time() + delai
        while True:
            vu = self.lit(nom)
            for t, x, y in vu:
                if re.search(motif, t, re.I) and not (panneau and x > PANNEAU[self.ecran]):
                    return t, x, y
            if time.time() > fin:
                raise Absent(f"« {motif} » absent. Lu : {' / '.join(t for t, x, _ in vu if x < PANNEAU[self.ecran])[:300]}")

    def montre(self, motif, delai=3, **k):
        try:
            return self.cherche(motif, delai, **k)
        except Absent:
            return None

    def touche(self, motif, delai=15, panneau=True):
        t, x, y = self.cherche(motif, delai, panneau)
        self.tape(x, y)
        return t

    def ecrit(self, mot):
        """Clavier AZERTY du DHU en 1280x720."""
        for c in mot:
            for ligne, (x, y) in {"azertyuiop": (325, 507), "qsdfghjklm": (325, 563), "wxcvbn": (395, 619)}.items():
                if c in ligne:
                    self.tape(x + 70 * ligne.index(c), y, 0.45)
        time.sleep(1.5)


def copie_outils():
    PARTAGE.mkdir(parents=True, exist_ok=True)
    for f in [ICI / "ocr.ps1", *ICI.glob("*.ini")]:
        (PARTAGE / f.name).write_bytes(f.read_bytes())


def lire(image):
    """[(texte, x, y)] : reconnaissance de texte de Windows, sur ce PC, image agrandie deux fois."""
    lance(["ffmpeg", "-v", "error", "-y", "-i", str(image), "-vf", "scale=iw*2:ih*2:flags=lanczos", str(PARTAGE / "ocr.png")], 30)
    r = lance(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", f"{PARTAGE_WIN}\\ocr.ps1",
               f"{PARTAGE_WIN}\\ocr.png"], 40)
    if r.returncode or b"FullyQualifiedErrorId" in r.stderr + r.stdout:
        raise RuntimeError("lecture de texte impossible : " + (r.stderr + r.stdout).decode("utf-8", "replace")[:200])
    trouve = re.findall(r"^(-?\d+) (-?\d+) (-?\d+) (-?\d+) \| (.*?)\r?$", r.stdout.decode("utf-8", "replace"), re.M)
    return [(t, (int(a) + int(c)) // 4, (int(b) + int(d)) // 4) for a, b, c, d, t in trouve]


def parle(texte):
    phrase = texte.replace("'", "''")
    subprocess.Popen(["powershell.exe", "-NoProfile", "-Command",
                      "Add-Type -AssemblyName System.Speech; $v=New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                      f"$v.SelectVoiceByHints('NotSet','NotSet',0,'fr-FR'); $v.Speak('{phrase}')"],
                     stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


# ---------------------------------------------------------------- séance

class Seance:
    def __init__(self, tel, sortie):
        self.tel, self.sortie, self.resultats, self.n = tel, sortie, [], None
        self.pose, self.play = False, ""
        self.car = None if tel.emulateur else Voiture(tel, sortie)
        self.eveil = threading.Event()
        self.env = {**os.environ, "ANDROID_HOME": str(ICI / "sdk"), "VOLT_GPS": "app", "VOLT_DISK_GUARD_DONE": "1",
                    "VOLT_PKG": PKG, "ANDROID_SERIAL": tel.serie, "SEANCE_SERIE": tel.serie, "SEANCE_ADB": tel.base[0],
                    "SEANCE_ADB_ARGS": " ".join(tel.base[1:-2]), "VOLT_OUT": str(sortie), "VOLT_GPS_STATE": str(sortie / "gps"),
                    "PATH": f"{ICI / 'sdk/platform-tools'}:{os.environ['PATH']}"}
        self.env.pop("VOLT_PORT", None)
        threading.Thread(target=self._veille, daemon=True).start()

    def _veille(self):
        """Écran allumé pendant les étapes [D] : une touche de réveil, aucun réglage changé."""
        while True:
            time.sleep(12)
            if self.eveil.is_set():
                self.tel.sh("input keyevent 224", delai=10)

    def dit(self, texte):
        print(f"{heure()} {texte}", flush=True)
        with open(self.sortie / "deroule.txt", "a", encoding="utf-8") as f:
            f.write(f"{heure()} {texte}\n")

    def demande(self, texte, fait, delai=600):
        """Dit un geste à voix haute, puis attend de le voir fait. Jamais dans la fenêtre du DHU."""
        self.dit(f">>> À FAIRE : {texte}")
        fin, redit = time.time() + delai, 0.0
        while time.time() < fin:
            if time.time() > redit:
                parle(texte)
                redit = time.time() + 45
            if fait():
                self.dit("    fait")
                return
            time.sleep(1.5)
        raise Absent(f"geste pas vu en {delai // 60} min : {texte}")

    def deverrouille(self):
        if self.tel.verrouille():
            self.demande("Déverrouille le téléphone et laisse-le posé.", lambda: not self.tel.verrouille())
        self.eveil.set()

    def verrouille(self):
        self.eveil.clear()
        if not self.tel.verrouille():
            self.demande("Verrouille le téléphone et laisse-le posé.", self.tel.verrouille)

    def gps(self, *a):
        lance([str(E2E / "gps.sh"), *map(str, a)], 40, env=self.env)

    def conduit(self, *a, delai=600):
        r = lance([sys.executable, str(E2E / "drive.py"), *map(str, a)], delai, env=self.env, text=True)
        with open(self.sortie / "drive.log", "a", encoding="utf-8") as f:
            f.write(r.stdout + r.stderr)
        return r.returncode == 0, ((r.stdout + r.stderr).strip().splitlines() or ["rien"])[-1]

    def attend(self, fait, delai, quoi):
        debut = time.time()
        while time.time() - debut < delai:
            if fait():
                return time.time() - debut
            time.sleep(0.7)
        raise Absent(f"{quoi} : toujours pas après {delai} s")

    def etape(self, n, titre, geste):
        """Joue une étape ; un échec est noté, la séance continue."""
        self.n, debut = n, time.time()
        self.dit(f"--- étape {n} : {titre}")
        depuis = self.tel.sh("date '+%m-%d %H:%M:%S.000'").strip()
        try:
            verdict, note = geste()
        except Absent as e:
            verdict, note = "FAIL", str(e)
        except Exception as e:  # une panne de l'outil ne dit rien de l'app
            verdict, note = "NON JOUÉE", f"panne de mon script : {type(e).__name__} {e}"[:300]
        if self.car and self.car.proc:
            try:
                self.car.capture(f"{n}-fin")
            except Absent:
                pass
        # Le journal de l'app d'essai seulement.
        pid = self.tel.sh(f"pidof {PKG}").split()
        if pid:
            (self.sortie / f"{n}-journal.txt").write_text(self.tel.adb("logcat", "-d", f"--pid={pid[0]}", "-T", depuis), encoding="utf-8")
        else:
            verdict, note = "FAIL", f"l'app d'essai n'est plus en marche. {note}"
        self.note(n, titre, verdict, note, f"{time.time() - debut:.0f} s")

    def note(self, *ligne):
        self.resultats.append(ligne)
        self.dit(f"    {ligne[2]} : {ligne[3]}")
        lignes = ["# Séance Android Auto sur DHU", "",
                  f"App d'essai {PKG}. Position, trajets et batterie simulés.",
                  "Un PASS se lit « vu sur le DHU », jamais « validé en voiture ». « À REGARDER » : la capture décide, pas le script.", "",
                  "| Étape | Titre | Résultat | Détail | Durée |", "|---|---|---|---|---|"]
        lignes += ["| " + " | ".join(str(c).replace("|", "/").replace("\n", " ") for c in r) + " |" for r in self.resultats]
        (self.sortie / "RESULTATS.md").write_text("\n".join(lignes) + "\n", encoding="utf-8")

    # --- installation et retrait

    def prepare(self, apk):
        t = self.tel
        if t.installee():
            raise SystemExit(f"{PKG} est déjà sur le téléphone : je n'y touche pas, je m'arrête.")
        self.play = t.version_play()
        self.dit(f"app de Google Play avant : {self.play or 'absente'}")
        r = t.adb("install", "-g", str(apk) if t.emulateur else win(apk), delai=400)
        self.pose = t.installee()
        if "Success" not in r:
            raise SystemExit("installation refusée : " + r[-300:])
        t.sh(f"cmd locale set-app-locales {PKG} --locales fr-FR")
        reponse = t.scenario(f"--es at '{AMIENS[0]},{AMIENS[1]}'")
        self.dit(f"position simulée avant l'ouverture : {reponse or 'sans réponse'}")
        if reponse != "simulated":
            raise SystemExit("la position simulée est refusée, je n'ouvre pas l'app")
        self.gps("start", *AMIENS)
        self.dit(f"véhicule : {t.voiture(E208, 62)}")
        self.deverrouille()
        t.ouvre()
        self.premier_lancement()

    def premier_lancement(self):
        """Du premier écran à l'accueil, avec la carte de la Somme prise sur notre serveur."""
        t, fin, textes = self.tel, time.time() + 420, []
        while time.time() < fin:
            textes = t.textes()
            v = {i: (x, y) for _, i, x, y in textes if i}
            if "volt_home_search" in v and self.cartes():
                self.dit("accueil atteint, cartes : " + ", ".join(self.cartes()))
                return
            for bouton in ("volt_nearby_download", "volt_first_run_main", "volt_maps_dl_main"):
                if bouton in v:
                    t.tape(*v[bouton])
                    break
            time.sleep(3)
        raise SystemExit(f"premier lancement bloqué : {[x[0] for x in textes if x[0]][:12]}")

    def cartes(self):
        return [Path(c).name for c in self.tel.sh(f"ls -1 /sdcard/Android/data/{PKG}/files/*/*.mwm 2>/dev/null").split() if CARTE in c]

    def range(self):
        self.eveil.clear()
        if self.car:
            self.car.ferme()
        if not self.pose:
            return
        if not self.tel.branche():
            self.demande("Rebranche le câble : il me reste à retirer l'app d'essai.", self.tel.branche, 900)
        self.gps("stop")
        if self.car:
            self.tel.adb("forward", "--remove", "tcp:5277")
        d = self.tel.adb("exec-out", "run-as", PKG, "sh", "-c", "'cat files/diagnostics/*'", brut=True)
        (self.sortie / "diagnostics.txt").write_bytes(d)
        self.dit(f"retrait de l'app d'essai : {self.tel.adb('uninstall', PKG, delai=120).strip()}")
        apres = self.tel.version_play()
        self.dit("app de Google Play : " + ("inchangée" if apres == self.play else f"CHANGÉE, avant {self.play}, après {apres}"))

    # --- gestes en voiture

    def accueil(self):
        """L'accueil de VoltNav dans la voiture, d'où que l'on parte."""
        c = self.car
        for _ in range(8):
            if self.tel.guide() and not c.montre(TELEPHONE, 0):
                self.arrete()
            vu = [t for t, *_ in c.lit()]
            if any("Domicile" in t for t in vu) and any(re.search("Signets|Catégories", t) for t in vu):
                return
            if any(re.search(TELEPHONE, t, re.I) for t in vu):
                c.touche("Reprendre|Afficher dans|Démarrer le trajet", panneau=False)
            elif "Annuler" in vu:
                c.touche("^Annuler$")
            else:
                c.tape(*(RETOUR if c.ecran == "standard" else (45, 48)))
        raise Absent("accueil de la voiture introuvable")

    def arrete(self):
        c = self.car
        c.tape(*ROUE[c.ecran])
        if not c.montre("Arrêter le guidage"):
            c.tape(*ROUE[c.ecran])  # le premier appui n'a fait que rappeler les boutons
        c.touche("Arrêter le guidage")
        if c.montre("^Terminer$", 4):
            c.touche("^Terminer$", panneau=False)
        self.attend(lambda: not self.tel.guide(), 15, "fin du guidage")

    def lieu(self, mot, nom, prefixe):
        """De l'accueil à la fiche du trajet ; rend (lieu et itinéraire dès la première capture, durée jusqu'à Démarrer)."""
        c = self.car
        c.touche("^Recherche$")
        if c.ecran == "standard":
            c.tape(400, 64)
            c.ecrit(mot)
        ligne = next(((x, y) for t, x, y in c.lit(f"{prefixe}-recherche") if re.match(f"{nom}$", t, re.I) and y > 100), None)
        if not ligne:
            raise Absent(f"{nom} absent des résultats ou des dernières recherches")
        debut = time.time()
        c.tape(*ligne, 0.3)
        vu = c.lit(f"{prefixe}-lieu-0")
        if c.ecran != "standard" and any(re.search("km", t) for t, *_ in vu) and not any("Trajet" in t for t, *_ in vu):
            debut = time.time()  # l'appui a rejoué une ancienne recherche : voici ses résultats
            c.touche(f"^{nom}$")
            vu = c.lit(f"{prefixe}-lieu-0")
        lu = [t for t, *_ in vu]
        aussitot = any(re.search(nom, t, re.I) for t in lu) and any(re.search("Calcul|Itinéraire", t) for t in lu)
        c.cherche("Démarrer|Partir quand", 90, True, f"{prefixe}-lieu-1")
        return aussitot, time.time() - debut

    def demarre(self):
        self.car.touche("Démarrer$|Partir quand")
        return self.attend(self.tel.guide, 60, "guidage après Démarrer")

    def pret_en_guidage(self, niveau=62):
        """Guidage Amiens vers Abbeville, voiture à Amiens."""
        self.accueil()
        self.tel.voiture(E208, niveau)
        self.gps("set", *AMIENS)
        time.sleep(3)
        self.lieu("abbeville", "Abbeville", f"{self.n}-prep")
        self.demarre()

    def guidage_en_voiture(self, nom, delai=40):
        """Le guidage est revenu seul : l'app guide et l'écran ne renvoie pas au téléphone."""
        debut, vu = time.time(), []
        while time.time() - debut < delai:
            vu = [t for t, *_ in self.car.lit(nom)]
            if any(re.search(TELEPHONE, t, re.I) for t in vu):
                raise Absent("« Vous utilisez maintenant VoltNav sur le téléphone » : guidage pas revenu seul")
            if any(re.search(r"\d\d:\d\d • ", t) for t in vu) and self.tel.guide():
                return time.time() - debut
        raise Absent(f"pas de guidage à l'écran après {delai} s : {' / '.join(vu)[:200]}")

    def coupures(self, fois=3):
        durees = []
        for i in range(1, fois + 1):
            self.car.ferme()
            time.sleep(20)
            self.car.ouvre()
            durees.append(f"{self.guidage_en_voiture(f'{self.n}-retour-{i}'):.0f} s")
        return "PASS", f"{fois} fois sur {fois}, guidage à l'écran {', '.join(durees)} après la reconnexion"

    def fiche(self):
        return [t for t, x, y in self.car.lit(f"{self.n}-fiche") if x < PANNEAU["standard"] and y > 95]

    # --- les 24 étapes

    def e1(self):
        self.accueil()
        aussitot, s = self.lieu("abbeville", "Abbeville", f"{self.n}")
        return ("PASS" if aussitot else "À REGARDER"), (f"trajet prêt en {s:.0f} s ; première capture "
                                                        f"{'avec' if aussitot else 'sans'} le lieu et l'itinéraire")

    def e2(self):
        c = self.car
        self.accueil()
        c.touche("^Domicile$")
        coupes = [t for t in c.gauche(f"{self.n}-domicile") if re.search(COUPE, t)]
        self.accueil()
        c.touche("^Catégories$")
        coupes += [t for t in c.gauche(f"{self.n}-categories") if re.search(COUPE, t)]
        return ("FAIL", f"texte coupé : {coupes}") if coupes else ("À REGARDER", "aucun « … » lu ; à confirmer sur les captures")

    def e3(self):
        self.accueil()
        self.lieu("abbeville", "Abbeville", "3")
        self.car.tape(1180, 640, 6)
        apres = self.fiche()
        ok = any("abbeville" in t.lower() for t in apres)
        return ("PASS" if ok else "FAIL"), "après l'appui : " + " / ".join(apres)[:160]

    def e4(self):
        c = self.car
        self.accueil()
        self.lieu("abbeville", "Abbeville", "4")
        time.sleep(12)  # les autres itinéraires viennent après le premier
        avant = self.fiche()
        bulle = next(((x, y) for t, x, y in c.lit("4-carte")
                      if x > PANNEAU["standard"] and re.fullmatch(r"(\d+ ?h ?)?\d+ ?min", t)), None)
        change, note = False, "aucune autre durée lue sur la carte"
        if bulle:
            c.tape(*bulle, 8)
            milieu = self.fiche()
            if not any("abbeville" in t.lower() for t in milieu):
                return "FAIL", "la destination a changé après l'appui sur un autre itinéraire : " + " / ".join(milieu)[:160]
            change = milieu != avant
            note = f"appui sur la carte : {'itinéraire changé' if change else 'rien n’a changé'}"
        c.tape(*ITINERAIRES)
        c.cherche("Itinéraires", 8, True)
        lignes = [(t, x, y) for t, x, y in c.lit("4-liste") if x < PANNEAU["standard"] and re.search(r"\d+ min", t)]
        if len(lignes) < 2:
            return "NON JOUÉE", f"{note} ; {len(lignes)} itinéraire dans la liste"
        c.tape(*lignes[1][1:], 8)
        apres = self.fiche()
        if not any("abbeville" in t.lower() for t in apres):
            return "FAIL", f"{note} ; destination perdue après le choix dans la liste"
        return ("PASS" if change else "À REGARDER"), f"{note} ; choix « {lignes[1][0]} » dans la liste : " + " / ".join(apres)[:140]

    def e5(self):
        self.accueil()
        self.lieu("abbeville", "Abbeville", "5")
        demande = self.car.montre("Télécharger", 2, panneau=True)
        if demande:
            return "FAIL", f"l'écran demande encore une carte : {demande[0]}"
        return "PASS", f"seule carte présente : {', '.join(self.cartes())} ; « Démarrer » affiché, aucune demande de carte"

    def avant_six(self):
        """Le trajet se prépare sur le téléphone avant de le verrouiller."""
        self.accueil()
        self.gps("set", *AMIENS)
        self.tel.ouvre()
        self.tel.tape_texte("Aller sur le téléphone", 15)
        self.prepare_au_telephone(ABBEVILLE, "Abbeville")
        return "PASS", "trajet prêt sur le téléphone"

    def e6(self):
        c = self.car
        _, x, y = c.cherche("trajet pr.par", 20, nom="6-avant")
        c.tape(x, y, 0.2)
        s = self.attend(self.tel.guide, 120, "guidage du trajet préparé")
        self.guidage_en_voiture("6-guidage")
        return "PASS", f"guidage {s:.1f} s après l'appui, téléphone verrouillé : {self.tel.verrouille()}"

    def e7(self):
        c = self.car
        self.pret_en_guidage()
        self.tel.voiture(niveau=14)
        c.cherche("Ajouter l.arr", 60, nom=f"{self.n}-alerte")
        alerte = [t for t, *_ in lire(self.sortie / f"{self.n}-alerte.png")]
        c.touche("Ajouter l.arr", panneau=False)
        deux = c.montre(r"Borne|à la borne", 45, nom=f"{self.n}-deux-lignes")
        if any("INVI" in t for t in alerte):
            return "FAIL", "nom de borne brut [INVI] dans l'alerte"
        if not deux:
            return "FAIL", "pas de ligne « Borne » après l'ajout"
        coupe = [t for t in alerte if re.search(COUPE, t)]
        return ("À REGARDER" if coupe else "PASS"), f"alerte puis deux lignes ; texte peut-être coupé : {coupe or 'non'}"

    def e8(self):
        self.pret_en_guidage()
        return self.coupures()

    def e10(self):
        self.pret_en_guidage()
        self.car.tape(*TABLEAU, 5)
        self.car.capture("10-partage-avant")
        _, note = self.coupures()
        son = self.tel.musique()
        return ("À REGARDER" if son else "FAIL"), (f"{note} ; musique {'toujours en lecture' if son else 'arrêtée'} ; "
                                                   "carte noire ou non : voir les captures")

    def e11(self):
        t = self.tel
        self.pret_en_guidage()
        self.demande("Retire le câble du téléphone, puis attends ma voix.", lambda: not t.branche())
        self.car.ferme()
        time.sleep(15)
        self.demande("Remets le câble.", t.branche)
        time.sleep(4)
        self.car.ouvre(attente=90)
        s = self.guidage_en_voiture(f"{self.n}-retour", 60)
        return "PASS", f"guidage {s:.0f} s après la reconnexion, téléphone verrouillé : {t.verrouille()}"

    def e12(self):
        self.pret_en_guidage()
        self.tel.ouvre()
        if not self.tel.tape_texte("Aller sur le téléphone", 20):
            raise Absent("« Aller sur le téléphone » introuvable sur le téléphone")
        self.car.cherche("Reprendre la navigation", 15, nom="12-transfert")
        self.car.ferme()
        time.sleep(20)
        self.car.ouvre()
        self.car.cherche("Reprendre la navigation", 30, nom="12-retour")
        return ("PASS" if self.tel.guide() else "FAIL"), "guidage resté sur le téléphone, « Reprendre la navigation » en voiture"

    def e13(self):
        self.car.touche("Reprendre la navigation", panneau=False)
        return "PASS", f"guidage en voiture {self.guidage_en_voiture('13-guidage'):.0f} s après l'appui"

    def e14(self):
        if not self.tel.guide():
            self.pret_en_guidage()
        self.car.ferme()
        time.sleep(3)
        self.tel.ouvre()
        self.arrete_au_telephone()
        self.prepare_au_telephone(CORBIE, "Corbie")
        self.demarre_au_telephone()
        self.car.ouvre()
        self.car.cherche("Reprendre la navigation", 30, nom="14-retour")
        return ("PASS" if self.tel.guide() else "FAIL"), "nouveau guidage resté sur le téléphone, repris en voiture seulement sur demande"

    def e15(self):
        self.pret_en_guidage()
        avant = self.tel.guidage().get("left_m", 0)
        self.accueil()
        self.lieu("albert", "Albert", "15")
        self.demarre()
        time.sleep(4)
        apres = self.tel.guidage().get("left_m", 0)
        self.car.capture("15-guidage")
        return ("PASS" if apres and abs(apres - avant) > 5000 else "FAIL"), (
            f"{avant / 1000:.0f} km vers Abbeville, puis {apres / 1000:.0f} km vers Albert. Guidage terminé d'abord : la question "
            "« Changer de destination ? » ne vient qu'à la voix, elle n'est pas jouée")

    def e16(self):
        self.pret_en_guidage(12)
        if not self.car.montre("Borne|Recharge", 10, nom="16-avant"):
            return "NON JOUÉE", "aucun arrêt de recharge dans le trajet de départ"
        ok, dit = self.conduit("miss")
        garde = self.car.montre("Borne|Recharge", 15, nom="16-apres")
        return ("PASS" if ok and garde else "FAIL"), f"{dit} ; arrêt {'gardé' if garde else 'perdu'}"

    def e17(self):
        c = self.car
        self.pret_en_guidage(12)
        borne = c.montre(r"Borne dans \d+", 15, nom="17-avant")
        if not borne:
            return "NON JOUÉE", "aucune borne annoncée"
        km = int(re.search(r"dans (\d+)", borne[0])[1])
        _, dit = self.conduit("go", km + 0.5)
        question = c.montre(r"niveau|charg|batterie", 60, nom="17-question")
        self.tel.voiture(niveau=60)
        _, repart = self.conduit("go", 3)
        c.capture("17-reparti")
        return ("À REGARDER" if question and self.tel.guide() else "FAIL"), (
            f"borne à {km} km, {dit} ; question : {question and question[0]} ; ensuite {repart}")

    def arrivee(self, nom):
        lu = [re.search(r"(\d+) ?%", t) for t, _, y in self.car.lit(nom) if y > 560]
        return next((int(m[1]) for m in lu if m), None)

    def e18(self):
        c = self.car
        self.pret_en_guidage()
        time.sleep(8)
        avant = self.arrivee("18-avant")
        self.tel.voiture(CLIO)
        time.sleep(12)
        c.capture("18-clio")
        self.tel.voiture(E208)
        time.sleep(15)
        apres = self.arrivee("18-apres")
        if avant is None or apres is None:
            return "À REGARDER", f"arrivée lue : {avant} puis {apres}"
        return ("PASS" if abs(avant - apres) <= 1 else "FAIL"), (
            f"arrivée {avant} % puis {apres} % après Clio et retour. Changement envoyé par adb : l'écran « Véhicule » le refuse "
            "pendant le guidage, c'est écrit ainsi dans le code")

    def e19(self):
        c = self.car
        self.pret_en_guidage()
        c.touche(r"62.{0,2}%", 10)
        c.capture("19-batterie")
        self.jauge("+", 67)
        vu = c.montre(r"67.{0,2}%", 10, nom="19-corrige")
        c.tape(*ROUE["standard"])
        coupe = [t for t in c.gauche("19-reglages") if re.search(COUPE, t)]
        return ("FAIL" if not vu or coupe else "À REGARDER"), f"67 % {'affiché' if vu else 'absent'} ; textes coupés : {coupe or 'aucun lu'}"

    def jauge(self, signe, attendu):
        """« +5 % » ou « −5 % » sur la page de la batterie, sinon le niveau écrit dans la jauge."""
        c = self.car
        motif = (r"^\+ ?5 ?%" if signe == "+" else r"^[-−–—] ?5 ?%") + f"|^{attendu}$"
        c.touche(motif, 10)
        self.attend(lambda: re.sub(r"\D", "", str(self.tel.guidage().get("now"))) == str(attendu), 20, f"batterie à {attendu} %")

    def garde(self, trace):
        """Part de l'itinéraire choisi qui est encore là, en %."""
        return 100 * len(trace & self.tel.trace()) // max(1, len(trace))

    def e20(self):
        c = self.car
        self.pret_en_guidage()
        for avant, signe, apres in ((62, "+", 67), (67, "-", 62)):
            if not c.montre(f"{avant}.{{0,2}}%", 3, panneau=True):
                c.tape(900, 400)  # rappelle les boutons
            c.touche(f"{avant}.{{0,2}}%", 10)
            c.capture(f"20-page-{avant}")
            self.jauge(signe, apres)
            self.guidage_en_voiture(f"20-apres-{apres}")
        return "PASS", "62 % puis 67 % puis 62 %, guidage revenu après chaque correction"

    def e21(self):
        c = self.car
        self.pret_en_guidage()
        self.gps("silence")
        c.cherche("Position perdue", 90, nom="21-perdue")
        if not self.tel.guide():
            return "FAIL", "le guidage s'est arrêté avec la position"
        self.gps("start", *AMIENS)
        fin = time.time() + 40
        while c.montre("Position perdue", 0, nom="21-retour"):
            if time.time() > fin:
                return "FAIL", "« Position perdue » reste après le retour de la position"
        return "PASS", f"« Position perdue » dit, puis guidage à l'écran {self.guidage_en_voiture('21-guidage'):.0f} s après"

    def e24(self):
        """Les captures du dossier de Google : fiche du trajet et guidage, chacune de jour puis de nuit."""
        c = self.car
        self.accueil()
        self.tel.voiture(E208, 62)
        self.gps("set", *AMIENS)
        time.sleep(3)
        self.lieu("abbeville", "Abbeville", f"{self.n}-prep")
        try:
            for ecran in ("trajet", "guidage"):
                if ecran == "guidage":
                    c.dit("day")
                    self.demarre()
                    self.guidage_en_voiture(f"{self.n}-depart")
                for lumiere in ("day", "night"):
                    c.dit(lumiere)
                    time.sleep(12)  # la carte redessine ses rues dans l'autre palette
                    c.capture(f"{self.n}-{ecran}-{'jour' if lumiere == 'day' else 'nuit'}")
        finally:
            c.dit("day")
        return "À REGARDER", "quatre captures : carte claire de jour, sombre de nuit, textes lisibles, heure d'arrivée sur la carte de Google"

    def autre_itineraire(self):
        """Guidage vers Abbeville par le deuxième itinéraire de la liste ; rend ses points."""
        c = self.car
        self.accueil()
        self.tel.voiture(E208, 62)
        self.gps("set", *VILLERS)
        time.sleep(3)
        self.lieu("abbeville", "Abbeville", f"{self.n}-prep")
        time.sleep(12)
        for _ in range(3):  # le bouton disparaît quand VoltNav change d'itinéraire : l'appui est alors perdu
            c.tape(*ITINERAIRES)
            if c.montre("Itinéraires", 8, panneau=True):
                break
        c.cherche("Itinéraires", 8, True)
        propose = self.tel.trace()  # une fois les itinéraires comparés : VoltNav peut en montrer un autre
        lignes = [(x, y) for t, x, y in c.lit(f"{self.n}-liste") if x < PANNEAU["standard"] and re.search(r"\d+ min", t)]
        if len(lignes) < 2:
            raise Absent("un seul itinéraire dans la liste")
        c.tape(*lignes[1], 8)
        self.demarre()
        choisi = self.tel.trace()
        if not choisi or len(choisi & propose) > 0.95 * len(choisi):
            raise Absent("le guidage suit l'itinéraire proposé, pas celui choisi")
        return choisi

    def e22(self):
        c, notes, bon = self.car, [], True
        choisi = self.autre_itineraire()

        def controle(quoi, arrets):
            nonlocal bon
            part, n = self.garde(choisi), self.tel.guidage().get("via", 0)
            bon = bon and part >= 80 and n == arrets
            notes.append(f"{quoi} : {part} % de l'itinéraire choisi, {n} arrêt")

        self.coupures(1)
        controle("après une coupure", 0)
        self.tel.voiture(niveau=25)
        c.touche("Ajouter l.arr", 90, panneau=False)
        time.sleep(20)
        c.capture("22-ajoute")
        controle("arrêt ajouté", 1)
        self.coupures(1)
        controle("après une autre coupure", 1)
        self.tel.voiture(niveau=62)
        c.touche("Retirer l.arr", 90, panneau=False)
        time.sleep(20)
        c.capture("22-retire")
        controle("arrêt retiré", 0)
        return ("PASS" if bon else "FAIL"), " ; ".join(notes)

    def e23(self):
        c = self.car
        choisi = self.autre_itineraire()
        self.tel.sh(f"am force-stop {PKG}")
        # Avant tout écran : une app tuée oublie la position simulée.
        if self.tel.scenario(f"--es at '{VILLERS[0]},{VILLERS[1]}'") != "simulated":
            raise Absent("position simulée refusée après la fermeture")
        seul = c.montre("trajet pr.par|Démarrer$|Partir quand", 25, nom="23-seul")
        if not seul:
            c.ferme()
            time.sleep(5)
            c.ouvre()
        c.cherche("trajet pr.par|Démarrer$|Partir quand", 60, nom="23-retour")
        part = self.garde(choisi)
        c.touche("trajet pr.par|Démarrer$|Partir quand", panneau=False)
        self.attend(self.tel.guide, 90, "guidage repris")
        self.guidage_en_voiture("23-guidage")
        return ("PASS" if part >= 80 else "FAIL"), (
            f"trajet revenu {'seul' if seul else 'après une reconnexion du DHU'}, {part} % de l'itinéraire choisi, puis guidage")

    # --- gestes au téléphone

    def prepare_au_telephone(self, arrivee, nom):
        self.tel.itineraire(arrivee, nom)
        self.attend(lambda: "start" in self.tel.vues(), 90, "trajet prêt sur le téléphone")

    def demarre_au_telephone(self):
        t, fin = self.tel, time.time() + 120
        while time.time() < fin and not t.guide():
            textes = t.textes()
            v = {i: (x, y) for _, i, x, y in textes if i} or t.vues()
            accord = next(((x, y) for s, _, x, y in textes if re.search("^(Accepter|OK|Ok)$", s)), None)
            question = "volt_quick_ok" if "volt_battery_picker_slider" in v else "volt_quick_skip"
            geste = accord or next((v[b] for b in (question, "volt_battery_picker_ok", "volt_trip_ask_level", "start") if b in v), None)
            if geste:
                t.tape(*geste)
            time.sleep(2)
        if not t.guide():
            raise Absent("guidage pas démarré sur le téléphone")

    def arrete_au_telephone(self):
        t = self.tel
        if not t.tape_vue("volt_nav_more"):
            raise Absent("panneau de guidage introuvable sur le téléphone")
        time.sleep(1.5)
        if not t.tape_vue("stop"):
            raise Absent("bouton d'arrêt introuvable sur le téléphone")
        t.tape_texte("^Terminer le trajet$", 25)
        self.attend(lambda: not t.guide(), 15, "fin du guidage sur le téléphone")

    # --- déroulé

    def serveur(self):
        try:
            self.car.ouvre("standard", 12)
            return True
        except Absent:
            self.car.ferme()
            return False

    def joue(self):
        e, c = self.etape, self.car
        self.demande("Dans les paramètres développeur d'Android Auto, démarre le serveur de l'unité principale, "
                     "puis laisse le téléphone déverrouillé.", self.serveur, 900)
        # Conducteur présent, téléphone déverrouillé.
        e(1, "Rechercher Abbeville (standard)", self.e1)
        e(12, "Aller sur le téléphone, couper, revenir", self.e12)
        e(13, "Reprendre la navigation", self.e13)
        e(14, "Autre guidage lancé sur le téléphone", self.e14)
        e(9, "3 coupures, déverrouillé", self.e8)
        e("11-D", "Vrai câble, déverrouillé", self.e11)
        e("6-prepa", "Préparer sur le téléphone", self.avant_six)
        self.geste("Lance ta musique sur le téléphone.", self.tel.musique)
        self.verrouille()
        # Verrouillé, encore deux gestes.
        e(6, "Démarrer le trajet préparé, verrouillé", self.e6)
        e(10, "3 coupures avec la musique, vue partagée", self.e10)
        self.geste("Mets ta musique en pause, sans déverrouiller.", lambda: not self.tel.musique())
        e("11-V", "Vrai câble, verrouillé", self.e11)
        self.dit(">>> À FAIRE : plus rien à faire avant la fin, laisse le téléphone branché et posé.")
        parle("Plus rien à faire avant la fin. Laisse le téléphone branché et posé.")
        c.ferme()  # la vue partagée de l'étape 10 ne doit pas rester
        c.ouvre()
        e(8, "3 coupures, verrouillé", self.e8)
        e(3, "Appui sur la carte pendant la préparation", self.e3)
        e(4, "Autre itinéraire, carte puis liste", self.e4)
        e(5, "Carte voisine absente", self.e5)
        e(15, "Autre destination", self.e15)
        e(16, "Sortie manquée, arrêt gardé", self.e16)
        e(17, "Arriver à la borne et repartir", self.e17)
        e(18, "Changer de véhicule et revenir", self.e18)
        e(19, "Corriger le niveau, réglages", self.e19)
        e(20, "Batterie montée puis baissée à la main", self.e20)
        e(21, "Position perdue puis revenue", self.e21)
        e(22, "Itinéraire choisi gardé : coupures, arrêt ajouté puis retiré", self.e22)
        e(23, "App fermée de force puis reprise", self.e23)
        e("24-standard", "Jour et nuit (standard)", self.e24)
        e("2-standard", "Textes (standard)", self.e2)
        e("7-standard", "Alerte et arrêt (standard)", self.e7)
        for ecran in ("wide", "small"):
            e(f"ecran-{ecran}", f"Passer à l'écran {ecran}", lambda ecran=ecran: self.change_ecran(ecran))
            e(f"1-{ecran}", f"Rechercher Abbeville ({ecran})", self.e1)
            e(f"7-{ecran}", f"Alerte et arrêt ({ecran})", self.e7)
            e(f"24-{ecran}", f"Jour et nuit ({ecran})", self.e24)
            e(f"2-{ecran}", f"Textes ({ecran})", self.e2)

    def geste(self, texte, fait):
        try:
            self.demande(texte, fait, 300)
        except Absent as x:
            self.dit(f"    {x}, je continue")

    def change_ecran(self, ecran):
        self.accueil()
        self.car.ferme()
        time.sleep(5)
        self.car.ouvre(ecran)
        return "PASS", "connecté"

    def repete(self):
        """Sans DHU : ce que la séance fait sur le téléphone."""
        e, t = self.etape, self.tel

        def r1():
            self.prepare_au_telephone(ABBEVILLE, "Abbeville")
            self.demarre_au_telephone()
            return "PASS", str(t.guidage())

        def r2():
            ok, dit = self.conduit("go", 5)
            return ("PASS" if ok else "FAIL"), dit

        def r3():
            self.arrete_au_telephone()
            return "PASS", "guidage arrêté"

        def r4():
            self.gps("set", *AMIENS)
            time.sleep(3)
            self.prepare_au_telephone(CORBIE, "Corbie")
            self.demarre_au_telephone()
            return "PASS", str(t.guidage())

        def r6():
            self.arrete_au_telephone()
            self.gps("stop")
            dit = t.scenario("--es at off").strip()
            time.sleep(8)
            vues = re.findall(r"provider = (\w+)", t.sh("logcat -d -t 400 -s LocationState"))
            source = vues[-1] if vues else "aucune"
            return ("PASS" if dit == "real" and "Simulation" not in source else "FAIL"), f"réponse {dit}, dernière source : {source}"

        def r5():
            avant = t.verrouille()
            t.sh("input keyevent 223")
            time.sleep(3)
            return ("PASS" if t.verrouille() and not avant else "À REGARDER"), f"verrouillé : {avant} puis {t.verrouille()}"

        for n, titre, f in (("R1", "Préparer et démarrer au téléphone", r1), ("R2", "drive.py go 5", r2), ("R3", "Arrêter au téléphone", r3),
                            ("R4", "Autre trajet au téléphone", r4), ("R5", "Position réelle rendue", r6), ("R6", "Verrouillage vu", r5)):
            e(n, titre, f)


def win(p):
    return lance(["wslpath", "-w", str(p)], text=True).stdout.strip()


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("--telephone")
    a.add_argument("--apk", type=Path)
    a.add_argument("--sha256", help="empreinte attendue de l'APK, demandée pour un vrai téléphone")
    a.add_argument("--lire", type=Path)
    a = a.parse_args()
    if a.lire:
        copie_outils()
        print("\n".join(f"{x} {y} | {t}" for t, x, y in lire(a.lire)))
        return
    if not a.apk:
        raise SystemExit("--apk manque")
    disque = os.statvfs("/mnt/c")
    libres = 40 if a.telephone else 10  # 40 Go : règle du PC pour un émulateur ; la séance n'écrit que des captures
    if disque.f_bavail * disque.f_frsize < libres * 2**30:
        raise SystemExit(f"C: a moins de {libres} Go libres")
    if a.telephone:
        if a.telephone != "emulator-5556":
            raise SystemExit("la répétition ne se joue que sur emulator-5556")
        tel = Telephone(a.telephone, Path.home() / "Android/Sdk/platform-tools/adb")
    else:
        if hashlib.sha256(a.apk.read_bytes()).hexdigest() != a.sha256:
            raise SystemExit("ce n'est pas l'APK prévue")
        adb = sdk_windows() / "platform-tools/adb.exe"
        etats = collections.OrderedDict(l.split()[:2] for l in lance([str(adb), "-P", "5038", "devices"], text=True).stdout.splitlines()
                                        if "\t" in l and not l.startswith("emulator"))
        series = [s for s, etat in etats.items() if etat == "device"]
        if len(series) != 1:
            raise SystemExit(f"{len(series)} téléphone prêt {list(etats.values())} : branche le téléphone, accepte le débogage USB, puis relance")
        tel = Telephone(series[0], adb, ("-P", "5038"))
    sortie = profil() / "Documents/VoltNav/dhu" / f"{'repetition-' if a.telephone else ''}{datetime.datetime.now():%m%d-%H%M}"
    sortie.mkdir(parents=True)
    s = Seance(tel, sortie)
    try:
        s.prepare(a.apk)
        s.repete() if tel.emulateur else s.joue()
    finally:
        s.range()
        s.dit(f"résultats : {sortie}")
        if not tel.emulateur:
            fin = ("Séance finie. Coupe le serveur de l'unité principale dans Android Auto, coupe le débogage USB, "
                   "puis remets le Bloqueur automatique.")
            s.dit(f">>> À FAIRE : {fin}")
            parle(fin)


if __name__ == "__main__":
    main()
