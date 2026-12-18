"use strict";
// VoltNav test telemetry dashboard. No dependency, no external request: tracks are drawn without map tiles so
// positions never leave the private server.
(function () {
  const main = document.getElementById("main");
  const tip = document.getElementById("tip");
  const SVGNS = "http://www.w3.org/2000/svg";
  let token = sessionStorage.getItem("voltTelemetryToken") || "";
  let me = null;

  // ---------- helpers ----------
  function el(tag, attrs, ...kids) {
    const e = tag.startsWith("svg:") ? document.createElementNS(SVGNS, tag.slice(4)) : document.createElement(tag);
    for (const [k, v] of Object.entries(attrs || {})) {
      if (v === null || v === undefined || v === false) continue;
      if (k === "text") e.textContent = v;
      else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
      else e.setAttribute(k, v === true ? "" : v);
    }
    for (const k of kids.flat()) if (k !== null && k !== undefined) e.append(k.nodeType ? k : document.createTextNode(String(k)));
    return e;
  }
  const fmtDate = (ms) => ms ? new Date(ms).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" }) : "–";
  const fmtTime = (ms) => new Date(ms).toLocaleTimeString("fr-FR", { hour: "2-digit", minute: "2-digit" });
  const num = (v, d = 1) => (v === null || v === undefined || Number.isNaN(v)) ? "–" : Number(v).toLocaleString("fr-FR", { maximumFractionDigits: d });
  const esc = encodeURIComponent;

  // Relative to the page, so the dashboard also works under a path prefix (https://volt.hexoria.fr/telemetrie/).
  // Which sessions to show: real trips by default; emulator and synthetic data only on request, always flagged.
  let dataClass = sessionStorage.getItem("voltTelemetryData") || "real";
  const url = (path) => {
    if (!path.startsWith("/v1/") || path === "/v1/me" || dataClass === "real") return "." + path;
    return "." + path + (path.includes("?") ? "&" : "?") + "data=" + encodeURIComponent(dataClass);
  };

  async function api(path, opts = {}) {
    const r = await fetch(url(path), { ...opts, headers: { Authorization: "Bearer " + token, ...(opts.headers || {}) } });
    if (r.status === 401 || r.status === 403) { askToken("Jeton refusé (" + r.status + ")."); throw new Error("auth"); }
    if (!r.ok) throw new Error((await r.text()).slice(0, 200));
    const ct = r.headers.get("Content-Type") || "";
    return ct.includes("json") ? r.json() : r.text();
  }

  async function download(path, name) {
    const r = await fetch(url(path), { headers: { Authorization: "Bearer " + token } });
    const blob = await r.blob();
    const a = el("a", { href: URL.createObjectURL(blob), download: name });
    document.body.append(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 5000);
  }

  function exports(base, name, extra) {
    const sep = base.includes("?") ? "&" : "?";
    return el("div", { class: "row" },
      el("button", { class: "ghost", onclick: () => download(base + sep + "format=json", name + ".json"), text: "Export JSON" }),
      el("button", { class: "ghost", onclick: () => download(base + sep + "format=csv", name + ".csv"), text: "Export CSV" }),
      extra || null);
  }

  function table(rows, cols, onRow) {
    if (!rows || !rows.length) return el("div", { class: "empty", text: "Aucune donnée pour l'instant." });
    const head = el("tr", {}, cols.map((c) => el("th", { class: c.num ? "num" : null, text: c.label })));
    const body = rows.map((r) => el("tr", { class: onRow ? "click" : null, onclick: onRow ? () => onRow(r) : null },
      cols.map((c) => {
        const v = c.render ? c.render(r) : r[c.key];
        return el("td", { class: c.num ? "num" : null }, v && v.nodeType ? v : (c.num && typeof v === "number" ? num(v, c.d ?? 1) : (v ?? "–")));
      })));
    return el("div", { class: "tablewrap" }, el("table", {}, el("thead", {}, head), el("tbody", {}, body)));
  }

  function pill(text, kind) { return el("span", { class: "pill " + (kind || ""), text }); }
  function errPill(e) {
    if (e === null || e === undefined) return "–";
    const sign = e > 0 ? "+" : "";
    return pill(sign + num(e) + " pt" + (Math.abs(e) <= 2 ? "" : ""), Math.abs(e) <= 2 ? "good" : (Math.abs(e) <= 5 ? "warn" : "crit"));
  }
  function card(title, ...kids) { return el("section", { class: "card" }, title ? el("h2", { text: title }) : null, kids); }
  function tile(v, l) { return el("div", { class: "tile" }, el("div", { class: "v", text: v }), el("div", { class: "l", text: l })); }
  function legend(items) { return el("div", { class: "legend" }, items.map(([cls, label, dash]) => el("span", {}, el("i", { class: cls + (dash ? " dashlegend" : "") }), label))); }

  function showTip(ev, html) {
    tip.hidden = false;
    tip.replaceChildren(...html);
    const x = Math.min(ev.clientX + 12, window.innerWidth - tip.offsetWidth - 8);
    tip.style.left = x + "px"; tip.style.top = (ev.clientY + 12) + "px";
  }
  function hideTip() { tip.hidden = true; }

  // ---------- charts ----------
  // Line chart with one y-axis, crosshair + tooltip. series: [{cls, label, points:[[t,v]], dash}]
  function lineChart(series, opts = {}) {
    const W = 760, H = opts.h || 240, L = 40, R = 12, T = 10, B = 24;
    const all = series.flatMap((s) => s.points);
    if (!all.length) return el("div", { class: "empty", text: opts.empty || "Pas de série." });
    const xs = all.map((p) => p[0]), ys = all.map((p) => p[1]);
    let x0 = Math.min(...xs), x1 = Math.max(...xs); if (x1 === x0) x1 = x0 + 1;
    let y0 = opts.y0 ?? Math.min(...ys), y1 = opts.y1 ?? Math.max(...ys);
    if (y1 === y0) { y0 -= 1; y1 += 1; }
    const pad = (y1 - y0) * 0.08; y0 = opts.y0 ?? y0 - pad; y1 = opts.y1 ?? y1 + pad;
    const sx = (x) => L + (x - x0) / (x1 - x0) * (W - L - R), sy = (y) => T + (1 - (y - y0) / (y1 - y0)) * (H - T - B);
    const svg = el("svg:svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": opts.label || "graphique" });
    const g = el("svg:g", { class: "axis" });
    for (let i = 0; i <= 4; i++) {
      const y = y0 + (y1 - y0) * i / 4;
      g.append(el("svg:line", { x1: L, x2: W - R, y1: sy(y), y2: sy(y) }));
      g.append(el("svg:text", { x: L - 6, y: sy(y) + 4, "text-anchor": "end", text: num(y, 0) }));
    }
    for (let i = 0; i <= 4; i++) {
      const x = x0 + (x1 - x0) * i / 4;
      g.append(el("svg:text", { x: sx(x), y: H - 6, "text-anchor": "middle", text: opts.xfmt ? opts.xfmt(x) : fmtTime(x) }));
    }
    svg.append(g);
    for (const s of series) {
      if (!s.points.length) continue;
      const d = s.points.map((p, i) => (i ? "L" : "M") + sx(p[0]).toFixed(1) + " " + sy(p[1]).toFixed(1)).join("");
      svg.append(el("svg:path", { d, class: "line " + s.cls + (s.dash ? " dash" : "") }));
    }
    const cross = el("svg:line", { class: "cross", y1: T, y2: H - B, visibility: "hidden" });
    svg.append(cross);
    svg.addEventListener("pointermove", (ev) => {
      const box = svg.getBoundingClientRect();
      const x = x0 + ((ev.clientX - box.left) / box.width * W - L) / (W - L - R) * (x1 - x0);
      if (x < x0 || x > x1) { hideTip(); cross.setAttribute("visibility", "hidden"); return; }
      cross.setAttribute("x1", sx(x)); cross.setAttribute("x2", sx(x)); cross.setAttribute("visibility", "visible");
      const rows = [el("div", { text: opts.xfmt ? opts.xfmt(x) : fmtDate(x) })];
      for (const s of series) {
        if (!s.points.length) continue;
        let best = s.points[0];
        for (const p of s.points) if (Math.abs(p[0] - x) < Math.abs(best[0] - x)) best = p;
        rows.push(el("div", {}, el("b", { text: num(best[1]) + (opts.unit || "") }), " " + s.label));
      }
      showTip(ev, rows);
    });
    svg.addEventListener("pointerleave", () => { hideTip(); cross.setAttribute("visibility", "hidden"); });
    return el("div", {}, series.length > 1 ? legend(series.map((s) => ["b" + s.cls.slice(1), s.label, s.dash])) : null, svg);
  }

  // Horizontal bars around zero (prediction error per group), value labels at bar ends.
  function barChart(rows, labelOf, valueOf, unit) {
    const items = rows.filter((r) => valueOf(r) !== null && valueOf(r) !== undefined);
    if (!items.length) return el("div", { class: "empty", text: "Pas encore de trajet avec arrivée mesurée." });
    const W = 520, rowH = 28, L = 170, R = 64, H = items.length * rowH + 16;
    const vals = items.map(valueOf), m = Math.max(1, ...vals.map(Math.abs));
    const sx = (v) => L + (v + m) / (2 * m) * (W - L - R);
    const svg = el("svg:svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": "erreurs par groupe" });
    svg.append(el("svg:line", { class: "zero", x1: sx(0), x2: sx(0), y1: 4, y2: H - 8 }));
    items.forEach((r, i) => {
      const v = valueOf(r), y = 8 + i * rowH, a = sx(Math.min(0, v)), b = sx(Math.max(0, v));
      svg.append(el("svg:text", { x: L - 8, y: y + 15, "text-anchor": "end", text: labelOf(r) }));
      const rect = el("svg:rect", { x: a, y: y + 4, width: Math.max(2, b - a), height: rowH - 10, rx: 4, class: "bar" + (v < 0 ? " neg" : "") });
      rect.addEventListener("pointermove", (ev) => showTip(ev, [el("div", { text: labelOf(r) }), el("b", { text: num(v, 2) + unit })]));
      rect.addEventListener("pointerleave", hideTip);
      svg.append(rect);
      svg.append(el("svg:text", { x: v < 0 ? a - 4 : b + 4, y: y + 15, "text-anchor": v < 0 ? "end" : "start", text: (v > 0 ? "+" : "") + num(v, 2) + unit }));
    });
    return svg;
  }

  // Scatter of trips: x and y keys, tooltip per point, click opens the trip. A dashed zero line when y crosses 0.
  function scatter(rows, xKey, yKey, xLabel, yLabel) {
    const pts = rows.filter((r) => typeof r[xKey] === "number" && typeof r[yKey] === "number");
    if (!pts.length) return el("div", { class: "empty", text: "Pas encore de trajet avec ces données." });
    const W = 380, H = 260, L = 42, B = 34, T = 10, R = 10;
    let x0 = Math.min(...pts.map((r) => r[xKey])), x1 = Math.max(...pts.map((r) => r[xKey]));
    let y0 = Math.min(0, ...pts.map((r) => r[yKey])), y1 = Math.max(0, ...pts.map((r) => r[yKey]));
    if (x1 === x0) { x0 -= 1; x1 += 1; } if (y1 === y0) { y0 -= 1; y1 += 1; }
    const sx = (v) => L + (v - x0) / (x1 - x0) * (W - L - R), sy = (v) => T + (1 - (v - y0) / (y1 - y0)) * (H - T - B);
    const svg = el("svg:svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": yLabel + " selon " + xLabel });
    const g = el("svg:g", { class: "axis" });
    for (let i = 0; i <= 4; i++) {
      const y = y0 + (y1 - y0) * i / 4, x = x0 + (x1 - x0) * i / 4;
      g.append(el("svg:line", { x1: L, x2: W - R, y1: sy(y), y2: sy(y) }), el("svg:text", { x: L - 6, y: sy(y) + 4, "text-anchor": "end", text: num(y, 0) }),
        el("svg:text", { x: sx(x), y: H - 18, "text-anchor": "middle", text: num(x, 0) }));
    }
    g.append(el("svg:text", { x: (W + L) / 2, y: H - 2, "text-anchor": "middle", text: xLabel }));
    svg.append(g);
    if (y0 < 0 && y1 > 0) svg.append(el("svg:line", { class: "zero dash", x1: L, x2: W - R, y1: sy(0), y2: sy(0) }));
    for (const r of pts) {
      const c = el("svg:circle", { cx: sx(r[xKey]), cy: sy(r[yKey]), r: 6, class: "f1 ring" });
      c.addEventListener("pointermove", (ev) => showTip(ev, [el("div", { text: fmtDate(r.start_ms) + (r.engine_version ? " · " + r.engine_version : "") }),
        el("div", { text: `${xLabel} : ${num(r[xKey])}` }), el("b", { text: `${yLabel} : ${num(r[yKey])}` })]));
      c.addEventListener("pointerleave", hideTip);
      if (r.trip) c.addEventListener("click", () => go("#/t/" + esc(r.trip)));
      svg.append(c);
    }
    return el("div", {}, el("p", { class: "muted", text: yLabel }), svg);
  }

  // Track drawn on an equirectangular projection corrected by latitude; no tiles.
  function trackMap(geo) {
    const pts = (geo && geo.geometry && geo.geometry.coordinates) || [];
    if (pts.length < 2) return el("div", { class: "empty", text: "Pas de trace GPS (positions désactivées ou session sans déplacement)." });
    const W = 760, H = 360, P = 16;
    const lat0 = pts.reduce((s, p) => s + p[1], 0) / pts.length, k = Math.cos(lat0 * Math.PI / 180);
    const xs = pts.map((p) => p[0] * k), ys = pts.map((p) => p[1]);
    const minx = Math.min(...xs), maxx = Math.max(...xs), miny = Math.min(...ys), maxy = Math.max(...ys);
    const s = Math.min((W - 2 * P) / Math.max(maxx - minx, 1e-6), (H - 2 * P) / Math.max(maxy - miny, 1e-6));
    const ox = (W - (maxx - minx) * s) / 2, oy = (H - (maxy - miny) * s) / 2;
    const d = pts.map((p, i) => (i ? "L" : "M") + (ox + (p[0] * k - minx) * s).toFixed(1) + " " + (oy + (maxy - p[1]) * s).toFixed(1)).join("");
    const svg = el("svg:svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": "trace du trajet" },
      el("svg:rect", { class: "mapbg", x: 0, y: 0, width: W, height: H, rx: 10 }),
      el("svg:path", { d, class: "track" }));
    const [sx0, sy0] = [ox + (xs[0] - minx) * s, oy + (maxy - ys[0]) * s];
    const [sx1, sy1] = [ox + (xs[xs.length - 1] - minx) * s, oy + (maxy - ys[ys.length - 1]) * s];
    svg.append(el("svg:circle", { cx: sx0, cy: sy0, r: 6, class: "f3" }), el("svg:circle", { cx: sx1, cy: sy1, r: 6, class: "f2" }));
    const pr = geo.properties || {};
    return el("div", {}, svg, el("p", { class: "muted", text:
      `${pr.points} points · vitesse moy. ${num(pr.mean_speed_kmh)} km/h, max ${num(pr.max_speed_kmh)} km/h · D+ ${num(pr.climb_m, 0)} m, D− ${num(pr.descent_m, 0)} m · départ vert, arrivée orange` }));
  }

  function energyBlock(e) {
    const soc = e.soc.map((p) => [p[0], p[1]]), pred = e.pred_arrival.map((p) => [p[0], p[1]]), prud = e.pred_prudent;
    const kids = [lineChart([
      { cls: "s1", label: "SoC mesuré ou estimé (%)", points: soc },
      { cls: "s2", label: "SoC prévu à l'arrivée (%)", points: pred },
      { cls: "s3", label: "Prévision prudente (%)", points: prud, dash: true },
    ], { unit: " %", label: "SoC mesuré et prévu" })];
    if (e.consumption_wh_km.length || e.est_consumption_wh_km.length) {
      kids.push(el("h3", { text: "Consommation (Wh/km)" }), lineChart([
        { cls: "s1", label: "Réelle", points: e.consumption_wh_km },
        { cls: "s2", label: "Estimée", points: e.est_consumption_wh_km },
      ], { unit: " Wh/km", h: 180 }));
    }
    const i = e.integrated;
    kids.push(el("p", { class: "muted", text: `Énergie intégrée depuis la puissance mesurée : ${num(i.kwh_used, 2)} kWh consommés, ${num(i.kwh_regen, 2)} kWh récupérés, ${i.covered_s} s couvertes, ${i.holes_s} s de trous non extrapolés.` }));
    if (e.first_pred_minus_last_soc !== null) kids.push(el("p", {}, "Écart première prévision − dernier SoC : ", errPill(e.first_pred_minus_last_soc), el("span", { class: "muted", text: " (positif = trop optimiste)" })));
    if (e.contrib) kids.push(el("h3", { text: "Contributions du modèle (Wh)" }),
      barChart(Object.entries(e.contrib).map(([k, v]) => ({ k, v })), (r) => r.k, (r) => typeof r.v === "number" ? r.v : null, " Wh"));
    return kids;
  }

  // ---------- screens ----------
  const sessionCols = [
    { label: "Début", render: (r) => fmtDate(r.first_ms) },
    { label: "Appareil", key: "device" },
    { label: "Version", render: (r) => (r.app_version || "?") + (r.commit_sha ? " · " + r.commit_sha : "") },
    { label: "Véhicule", render: (r) => (r.vehicle_profile || "?") + (r.vehicle ? " · " + r.vehicle.slice(0, 6) : "") },
    { label: "Moteur", key: "engine_version" },
    { label: "Événements", key: "n_events", num: true, d: 0 },
    { label: "Crashs", render: (r) => r.n_crashes ? pill(String(r.n_crashes), "crit") : "0" },
    { label: "AA", key: "n_aa", num: true, d: 0 },
    { label: "Position", key: "location" },
  ];

  async function overview() {
    const [st, sessions] = await Promise.all([api("/v1/stats"), api("/v1/sessions?limit=200")]);
    const devices = [...new Set(sessions.map((s) => s.device))], versions = [...new Set(sessions.map((s) => s.app_version).filter(Boolean))];
    const fDev = el("select", {}, el("option", { value: "", text: "Tous les appareils" }), devices.map((d) => el("option", { value: d, text: d })));
    const fVer = el("select", {}, el("option", { value: "", text: "Toutes les versions" }), versions.map((d) => el("option", { value: d, text: d })));
    const holder = el("div");
    const render = () => holder.replaceChildren(table(sessions.filter((s) => (!fDev.value || s.device === fDev.value) && (!fVer.value || s.app_version === fVer.value)),
      sessionCols, (r) => go("#/s/" + esc(r.sid))));
    fDev.onchange = render; fVer.onchange = render; render();
    return [el("h1", { text: "Sessions de test" }),
      el("div", { class: "tiles" }, tile(num(st.sessions, 0), "sessions"), tile(num(st.trips, 0), "trajets"), tile(num(st.events, 0), "événements"),
        tile(num(st.crashes, 0), "crashs et sorties anormales"), tile(num(st.devices, 0), "appareils actifs"), tile(st.retention_days + " j", "conservation")),
      card(null, el("div", { class: "row" }, fDev, fVer), exports("/v1/sessions", "sessions"), holder)];
  }

  async function sessionView(sid) {
    const [s, track, energy, obd, mem] = await Promise.all([api("/v1/sessions/" + esc(sid)), api(`/v1/sessions/${esc(sid)}/track`),
      api(`/v1/sessions/${esc(sid)}/energy`), api(`/v1/sessions/${esc(sid)}/obd`), api(`/v1/sessions/${esc(sid)}/memory`)]);
    const types = Object.entries(s.types).map(([type, n]) => ({ type, n }));
    const typeSel = el("select", {}, el("option", { value: "", text: "Tous les types" }), types.map((t) => el("option", { value: t.type, text: `${t.type} (${t.n})` })));
    const evHolder = el("div");
    const loadEvents = async () => {
      const evs = await api(`/v1/sessions/${esc(sid)}/events?limit=100${typeSel.value ? "&type=" + esc(typeSel.value) : ""}`);
      evHolder.replaceChildren(el("p", { class: "muted", text: "100 premiers événements ; l'export contient tout." }), table(evs, [{ label: "Heure", render: (r) => fmtDate(r.t) }, { label: "Type", key: "type" },
        { label: "Champs", render: (r) => el("code", { text: JSON.stringify(r.f).slice(0, 180) }) }]));
    };
    typeSel.onchange = loadEvents; loadEvents();
    const base = `/v1/sessions/${esc(sid)}`;
    const del = me && me.role === "admin" ? el("button", { class: "danger", text: "Supprimer la session", onclick: async () => {
      if (!confirm("Supprimer définitivement cette session ?")) return;
      await api(base, { method: "DELETE" }); go("#/");
    } }) : null;
    return [el("h1", {}, "Session ", el("span", { class: "muted", text: sid })),
      el("p", { class: "muted", text: `${s.device} · VoltNav ${s.app_version || "?"} (${s.commit_sha || "?"}, ${s.build_type || "?"}) · ${s.vehicle_profile || "véhicule ?"} · ${num(s.usable_kwh)} kWh utiles · moteur ${s.engine_version || "?"} · ${s.phone_model || ""} SDK ${s.android_sdk || "?"} · ${fmtDate(s.first_ms)} → ${fmtDate(s.last_ms)} · fin : ${s.ended_reason || "non reçue"}` }),
      el("div", { class: "row" },
        el("button", { class: "ghost", text: "Rapport technique", onclick: () => showReport(base + "/report.md") }),
        el("button", { class: "ghost", text: "Événements JSON", onclick: () => download(base + "/events?format=json&limit=200000", sid + ".json") }),
        el("button", { class: "ghost", text: "Événements CSV", onclick: () => download(base + "/events?format=csv&limit=200000", sid + ".csv") }), del),
      el("div", { class: "grid" }, card("Parcours", trackMap(track)), card("Énergie", ...energyBlock(energy))),
      card("Trajets", table((s.trips || []).map(withErr), tripCols, (r) => go("#/t/" + esc(r.trip)))),
      el("div", { class: "grid" }, card("OBD2 : liaison", table(obd.links, obdLinkCols)), card("OBD2 : signaux", table(obd.signals, obdSigCols))),
      card("Mémoire (Mo)", lineChart([
        { cls: "s1", label: "PSS totale", points: mem.filter((p) => p[1] != null).map((p) => [p[0], p[1]]) },
        { cls: "s2", label: "Tas Java", points: mem.filter((p) => p[2] != null).map((p) => [p[0], p[2]]) },
        { cls: "s3", label: "Tas natif", points: mem.filter((p) => p[3] != null).map((p) => [p[0], p[3]]), dash: true },
      ], { unit: " Mo", h: 200, empty: "Pas de relevé mémoire." })),
      card("Événements", el("div", { class: "row" }, typeSel), evHolder)];
  }

  function withErr(t) {
    const e = { ...t };
    if (e.error_pts === undefined && e.soc_end_pct != null && e.soc_pred_end_pct != null) e.error_pts = e.soc_pred_end_pct - e.soc_end_pct;
    return e;
  }
  const tripCols = [
    { label: "Départ", render: (r) => fmtDate(r.start_ms) },
    { label: "Véhicule", key: "vehicle_profile" },
    { label: "Moteur", key: "engine_version" },
    { label: "Version", key: "app_version" },
    { label: "Distance", render: (r) => r.distance_m != null ? num(r.distance_m / 1000) + " km" : "–" },
    { label: "SoC départ", key: "soc_start_pct", num: true },
    { label: "Prévu arrivée", key: "soc_pred_end_pct", num: true },
    { label: "Réel arrivée", key: "soc_end_pct", num: true },
    { label: "Erreur", render: (r) => errPill(r.error_pts) },
    { label: "Prudent tenu", render: (r) => r.prudent_held == null ? "–" : (r.prudent_held ? pill("oui", "good") : pill("non", "crit")) },
    { label: "Recharges", render: (r) => r.charges ? `${r.charges} (+${num(r.charged_pct, 0)} pts)` : (r.charge_stops ? `${r.charge_stops} prévue(s)` : "0") },
    { label: "Erreur énergie", render: (r) => errPill(r.error_energy_pts) },
    { label: "Fin", render: (r) => r.complete === false ? pill(r.end_reason || "interrompu", "warn") : (r.end_reason || "–") },
    { label: "Recalculs", key: "n_recalc", num: true, d: 0 },
  ];
  const obdLinkCols = [{ label: "État", key: "state" }, { label: "Raison", key: "reason" }, { label: "Situation", key: "when" }, { label: "Nombre", key: "count", num: true, d: 0 }];
  const obdSigCols = [{ label: "Signal", key: "signal" }, { label: "Relevés", key: "samples", num: true, d: 0 },
    { label: "Invalides", render: (r) => r.invalid ? pill(String(r.invalid), "warn") : "0" }, { label: "Unité", key: "unit" },
    { label: "Fiabilité", render: (r) => Object.entries(r.trust || {}).map(([k, v]) => `${k} ${v}`).join(", ") }];

  async function trips() {
    const rows = await api("/v1/trips");
    return [el("h1", { text: "Historique des trajets" }), card(null, exports("/v1/trips", "trajets"), table(rows, tripCols, (r) => go("#/t/" + esc(r.trip))))];
  }

  async function tripView(id) {
    const d = await api("/v1/trips/" + esc(id));
    const t = d.trip;
    const note = t.complete === false ? "Trajet interrompu : aucune erreur calculée, sa consommation ne couvre qu'une partie de l'itinéraire prévu."
      : t.with_charges ? "Trajet avec recharges : pas de niveau d'arrivée central, l'erreur porte sur l'énergie (consommée = départ + rechargé − arrivée, contre l'énergie prévue au départ)."
        : "Trajet direct : erreur = niveau prévu à l'arrivée − niveau réel.";
    return [el("h1", {}, "Trajet ", el("span", { class: "muted", text: id })),
      card(null, table([t], tripCols), el("p", { class: "muted", text: note }),
        el("p", { class: "muted", text: `Énergie prévue au départ : ${num(t.pred_energy_pct)} pts · consommée : ${num(t.used_pct)} pts · mesurée par la puissance : ${num(t.used_kwh, 2)} kWh consommés, ${num(t.regen_kwh, 2)} kWh récupérés sur ${t.measured_s || 0} s · ${num(t.mean_speed_kmh, 0)} km/h de moyenne, D+ ${num(t.climb_m, 0)} m, ${num(t.temp_obs_c)} °C, vent ${num(t.wind_mps)} m/s` }),
        el("p", {}, el("a", { href: "#/s/" + esc(t.sid), text: "Voir la session" }))),
      el("div", { class: "grid" }, card("Parcours", trackMap(d.track)), card("Énergie", ...energyBlock(d.energy))),
      el("div", { class: "grid" },
        card("Évolution des prévisions", table(d.predictions, [{ label: "Heure", render: (r) => fmtDate(r.t) }, { label: "Raison", key: "reason" },
          { label: "SoC", key: "soc_pct", num: true }, { label: "Arrivée centrale", key: "soc_arrival_pct", num: true },
          { label: "Arrivée prudente", key: "soc_arrival_prudent_pct", num: true }, { label: "Reste (km)", render: (r) => r.remaining_m == null ? "–" : num(r.remaining_m / 1000) },
          { label: "Recharges", key: "charge_stops" }, { label: "Correction", key: "in_trip_ratio", num: true, d: 2 }])),
        card("Recharges détectées (niveau mesuré)", table(d.charges, [{ label: "Début", render: (r) => fmtDate(r.start_ms) },
          { label: "Fin", render: (r) => fmtDate(r.end_ms) }, { label: "Ajouté (pts)", key: "pts", num: true }])))];
  }

  async function energyScreen() {
    const rows = (await api("/v1/trips")).filter((r) => r.used_pct != null && r.pred_used_pct != null);
    // Scatter: predicted vs actual battery used (points), diagonal = perfect prediction.
    const W = 520, H = 380, L = 44, B = 32, T = 10, R = 10;
    let m = Math.max(5, ...rows.map((r) => Math.max(r.used_pct, r.pred_used_pct))); m = Math.ceil(m / 5) * 5;
    const sx = (v) => L + v / m * (W - L - R), sy = (v) => T + (1 - v / m) * (H - T - B);
    const svg = el("svg:svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": "prévu contre réel" });
    const g = el("svg:g", { class: "axis" });
    for (let i = 0; i <= 5; i++) {
      const v = m * i / 5;
      g.append(el("svg:line", { x1: L, x2: W - R, y1: sy(v), y2: sy(v) }), el("svg:text", { x: L - 6, y: sy(v) + 4, "text-anchor": "end", text: num(v, 0) }),
        el("svg:text", { x: sx(v), y: H - 14, "text-anchor": "middle", text: num(v, 0) }));
    }
    g.append(el("svg:text", { x: (W + L) / 2, y: H - 1, "text-anchor": "middle", text: "batterie consommée prévue (points)" }));
    svg.append(g, el("svg:line", { class: "zero dash", x1: sx(0), y1: sy(0), x2: sx(m), y2: sy(m) }));
    for (const r of rows) {
      const c = el("svg:circle", { cx: sx(r.pred_used_pct), cy: sy(r.used_pct), r: 6, class: "f1 ring" });
      c.addEventListener("pointermove", (ev) => showTip(ev, [el("div", { text: `${fmtDate(r.start_ms)} · ${r.vehicle_profile || "?"} · ${r.engine_version || "?"}` }),
        el("div", { text: `prévu ${num(r.pred_used_pct)} pts, réel ${num(r.used_pct)} pts` }), el("b", { text: `erreur ${num(r.error_pts)} pts` })]));
      c.addEventListener("pointerleave", hideTip);
      c.addEventListener("click", () => go("#/t/" + esc(r.trip)));
      svg.append(c);
    }
    return [el("h1", { text: "Analyse énergétique : prévu contre réel" }),
      el("div", { class: "grid" }, card("Batterie consommée réelle (axe vertical) contre prévue", rows.length ? svg : el("div", { class: "empty", text: "Pas encore de trajet complet (départ, prévision initiale et arrivée)." }),
        el("p", { class: "muted", text: "Au-dessus de la diagonale : VoltNav a sous-estimé la consommation." })),
      card("Trajets mesurés", table(rows, tripCols.filter((c) => ["Départ", "Véhicule", "Moteur", "Erreur"].includes(c.label)).concat([{ label: "Erreur relative", render: (r) => r.error_rel == null ? "–" : num(r.error_rel * 100, 0) + " %" }]), (r) => go("#/t/" + esc(r.trip)))))];
  }

  async function errors() {
    const sel = el("select", {}, [["vehicle,engine_version", "Véhicule et moteur"], ["vehicle_profile,engine_version", "Profil et moteur"],
      ["engine_version", "Moteur seulement"], ["app_version", "Version de l'app"]].map(([v, l]) => el("option", { value: v, text: l })));
    const holder = el("div");
    const load = async () => {
      const rows = await api("/v1/analysis/prediction-errors?group=" + esc(sel.value));
      const keys = sel.value.split(",");
      holder.replaceChildren(barChart(rows, (r) => keys.map((k) => (r[k] || "?").toString().slice(0, 18)).join(" · "), (r) => r.mean_error_pts, " pt"),
        exports("/v1/analysis/prediction-errors?group=" + esc(sel.value), "erreurs"),
        table(rows, keys.map((k) => ({ label: k, key: k })).concat([{ label: "Trajets", key: "trips", num: true, d: 0 },
          { label: "Erreur moy.", render: (r) => errPill(r.mean_error_pts) }, { label: "Médiane", key: "median_error_pts", num: true, d: 2 },
          { label: "Trajets énergie", key: "trips_energy", num: true, d: 0 }, { label: "Erreur énergie moy.", render: (r) => errPill(r.mean_error_energy_pts) },
          { label: "|Erreur| moy.", key: "mean_abs_error_pts", num: true, d: 2 }, { label: "Relative", render: (r) => r.mean_error_rel == null ? "–" : num(r.mean_error_rel * 100, 0) + " %" },
          { label: "Prudent tenu", render: (r) => r.prudent_held_share == null ? "–" : num(r.prudent_held_share * 100, 0) + " %" }])));
    };
    sel.onchange = load; await load();
    return [el("h1", { text: "Erreurs de prévision" }),
      card(null, el("p", { class: "muted", text: "Erreur = SoC prévu à l'arrivée (prévision initiale) − SoC réel à l'arrivée, trajets sans recharge arrivés à destination. Erreur énergie = énergie consommée − énergie prévue au départ, tous trajets arrivés, recharges comprises. Positive = trop optimiste. Les trajets interrompus sont exclus. Objectif de travail : 1 à 2 points sur les petits trajets après calibration, pas encore atteint tant que ce tableau ne le montre pas." }),
        el("div", { class: "row" }, sel), holder)];
  }

  async function crashes() {
    const rows = await api("/v1/crashes");
    const groups = {};
    for (const c of rows) (groups[c.signature] ||= []).push(c);
    const detail = el("div");
    const show = (c) => {
      const f = c.f;
      detail.replaceChildren(card(`${f.exception || f.reason || "?"} · ${fmtDate(c.t)}`,
        el("p", { class: "muted", text: `VoltNav ${c.app_version || "?"} (${c.commit_sha || "?"}) · ${c.phone_model || "?"} SDK ${c.android_sdk || "?"} · fil ${f.thread || "–"} · ${f.description || ""}` }),
        el("p", {}, el("a", { href: "#/s/" + esc(c.sid), text: "Session et contexte" })),
        el("h3", { text: "Trace" }), el("pre", { class: "stack", text: f.stack || f.trace || "(pas de trace : sortie native ou ANR sans fichier)" }),
        el("h3", { text: "Derniers événements avant le crash" }), el("pre", { class: "stack", text: f.breadcrumbs || "–" })));
      detail.scrollIntoView({ behavior: "smooth" });
    };
    const list = Object.values(groups).map((g) => ({ ...g[0], count: g.length, versions: [...new Set(g.map((x) => x.app_version))].join(", ") }));
    const [groupsRows, reports] = await Promise.all([api("/v1/analysis/crash-groups"), api("/v1/crash-reports")]);
    return [el("h1", { text: "Crashs et sorties anormales" }),
      card("Regroupés par signature", exports("/v1/analysis/crash-groups", "plantages-groupes"), table(groupsRows, [
        { label: "Dernier", render: (r) => fmtDate(r.last_ms) }, { label: "Type", key: "kind" },
        { label: "Événements", key: "count", num: true, d: 0 }, { label: "Rapports complets", key: "reports", num: true, d: 0 },
        { label: "Versions", key: "versions" }, { label: "Détail", render: (r) => (r.detail || "").slice(0, 80) }, { label: "Signature", key: "signature" }])),
      card("Rapports complets (tombstones, ANR, fermetures)", exports("/v1/crash-reports", "rapports"), table(reports, [
        { label: "Sortie", render: (r) => fmtDate(r.exit_ms) }, { label: "Type", render: (r) => pill(r.kind || "?", r.kind === "CRASH_NATIVE" || r.kind === "JAVA_CRASH" || r.kind === "ANR" ? "crit" : "warn") },
        { label: "Version", render: (r) => `${r.app_version || "?"} (${r.version_code || "?"})` }, { label: "Message", render: (r) => (r.abort_message || "").slice(0, 90) },
        { label: "Tombstone", render: (r) => r.tombstone_bytes ? num(r.tombstone_bytes / 1024, 0) + " ko" : "–" }, { label: "Signature", key: "signature" }],
      (r) => go("#/cr/" + esc(r.device) + "/" + esc(r.id)))),
      card("Événements de crash (télémétrie)", exports("/v1/crashes", "crashs"), table(list, [{ label: "Dernier", render: (r) => fmtDate(r.t) },
        { label: "Type", render: (r) => r.type === "crash" ? pill("Java", "crit") : pill(r.f.reason || "sortie", "warn") },
        { label: "Exception", render: (r) => (r.f.exception || r.f.description || "").toString().slice(0, 60) },
        { label: "Occurrences", key: "count", num: true, d: 0 }, { label: "Versions", key: "versions" }, { label: "Signature", key: "signature" }], show)),
      detail];
  }

  async function perf() {
    const [rows, mem, aa, cost] = await Promise.all([api("/v1/analysis/performance"), api("/v1/analysis/memory"),
      api("/v1/analysis/android-auto"), api("/v1/analysis/telemetry-cost")]);
    return [el("h1", { text: "Performances, mémoire et Android Auto" }),
      card(null, el("p", { class: "muted", text: "Images > 16,7 ms = saccadées. Mesuré sur le téléphone quand la carte est visible ; Android Auto non mesuré ici." }),
        exports("/v1/analysis/performance", "performances"),
        table(rows, [{ label: "Version", key: "app_version" }, { label: "Images", key: "frames", num: true, d: 0 },
          { label: "Saccadées", render: (r) => r.janky_share == null ? "–" : num(r.janky_share * 100, 1) + " %" },
          { label: "p95 image (ms)", key: "p95_frame_ms", num: true }, { label: "Mémoire méd. (Mo)", key: "pss_mb_median", num: true },
          { label: "Mémoire max (Mo)", key: "pss_mb_max", num: true }, { label: "Erreurs graphiques", key: "gfx_errors", num: true, d: 0 },
          { label: "Erreurs", key: "errors", num: true, d: 0 }])),
      card("Mémoire par version (Mo)", exports("/v1/analysis/memory", "memoire"), table(mem, [{ label: "Version", key: "app_version" },
        { label: "Relevés", key: "samples", num: true, d: 0 }, { label: "PSS méd.", key: "pss_mb_median", num: true }, { label: "PSS max", key: "pss_mb_max", num: true },
        { label: "Java méd.", key: "java_mb_median", num: true }, { label: "Java max", key: "java_mb_max", num: true },
        { label: "Natif méd.", key: "native_mb_median", num: true }, { label: "Natif max", key: "native_mb_max", num: true }])),
      card("Stabilité Android Auto", el("p", { class: "muted", text: "Connexions vues par l'app ; un plantage pendant une connexion compte dans « Plantages connectés »." }),
        table(aa, [{ label: "Version", key: "app_version" }, { label: "Sessions", key: "sessions", num: true, d: 0 },
          { label: "Connexions", key: "connections", num: true, d: 0 }, { label: "Durée (min)", render: (r) => num(r.connected_s / 60, 0) },
          { label: "Plantages connectés", render: (r) => r.crashes_connected ? pill(String(r.crashes_connected), "crit") : "0" },
          { label: "Déconnexions sans connexion", key: "unmatched_disconnects", num: true, d: 0 }])),
      card("Coût de la télémétrie", table(cost, [{ label: "Version", key: "app_version" }, { label: "Ko/h envoyés", key: "kb_per_hour", num: true },
        { label: "Requêtes/h", key: "requests_per_hour", num: true }, { label: "CPU s/h", key: "cpu_s_per_hour", num: true, d: 2 }, { label: "Heures mesurées", key: "hours", num: true }]))];
  }

  async function crashReport(device, id) {
    const base = `/v1/crash-reports/${esc(device)}/${esc(id)}`;
    const [r, text] = await Promise.all([api(base), api(base + "/text")]);
    return [el("h1", {}, "Rapport de plantage ", el("span", { class: "muted", text: id })),
      el("p", { class: "muted", text: `${r.kind || "?"} · VoltNav ${r.app_version || "?"} (${r.version_code || "?"}, ${r.commit_sha || "?"}) · sortie ${fmtDate(r.exit_ms)} · reçu ${fmtDate(r.received_ms)} · signature ${r.signature}` }),
      el("div", { class: "row" }, el("button", { class: "ghost", text: "Télécharger le texte", onclick: () => download(base + "/text", id + ".txt") }),
        r.has_tombstone ? el("button", { class: "ghost", text: "Télécharger le tombstone (.pb)", onclick: () => download(base + "/tombstone.pb", id + ".tombstone.pb") }) : null,
        r.sid ? el("a", { href: "#/s/" + esc(r.sid), text: "Session d'envoi" }) : null),
      el("p", { class: "muted", text: "Symbolisation : python3 tools/volt/telemetry/tombstone.py fichier.tombstone.pb --symbols <dossier des bibliothèques non strippées du même build>." }),
      card(null, el("pre", { class: "stack", text }))];
  }

  async function trend() {
    const rows = await api("/v1/analysis/error-trend");
    const pts = (k) => rows.filter((r) => typeof r[k] === "number").map((r) => [r.start_ms, r[k]]);
    return [el("h1", { text: "Évolution des erreurs de prévision" }),
      card("Erreur par trajet (points, positif = trop optimiste)", lineChart([
        { cls: "s1", label: "Erreur à l'arrivée (sans recharge)", points: pts("error_pts") },
        { cls: "s2", label: "Erreur d'énergie (recharges comprises)", points: pts("error_energy_pts"), dash: true },
      ], { unit: " pt", xfmt: (x) => new Date(x).toLocaleDateString("fr-FR"), empty: "Pas encore de trajet arrivé." })),
      card("Arrivée : prévision centrale, prudente et réalité (%)", lineChart([
        { cls: "s1", label: "Réel", points: pts("soc_end_pct") },
        { cls: "s2", label: "Prévu (central)", points: pts("soc_pred_end_pct") },
        { cls: "s3", label: "Prévu (prudent)", points: pts("soc_pred_prudent_pct"), dash: true },
      ], { unit: " %", xfmt: (x) => new Date(x).toLocaleDateString("fr-FR"), empty: "Pas encore de trajet arrivé." })),
      card("Trajets", exports("/v1/analysis/error-trend", "evolution"), table(rows.slice().reverse(), [
        { label: "Départ", render: (r) => fmtDate(r.start_ms) }, { label: "Moteur", key: "engine_version" }, { label: "Version", key: "app_version" },
        { label: "Prévu", key: "soc_pred_end_pct", num: true }, { label: "Prudent", key: "soc_pred_prudent_pct", num: true }, { label: "Réel", key: "soc_end_pct", num: true },
        { label: "Erreur", render: (r) => errPill(r.error_pts) }, { label: "Erreur énergie", render: (r) => errPill(r.error_energy_pts) },
        { label: "Complet", render: (r) => r.complete === false ? pill("non", "warn") : "oui" }], (r) => go("#/t/" + esc(r.trip))))];
  }

  async function conditionsScreen() {
    const [rows, types] = await Promise.all([api("/v1/analysis/conditions"), api("/v1/analysis/trip-types")]);
    return [el("h1", { text: "Influence des conditions" }),
      el("p", { class: "muted", text: "Un point par trajet arrivé. Erreur en points (positif = trop optimiste). Peu de trajets = aucune conclusion : ces graphiques servent à repérer une tendance, pas à régler un coefficient." }),
      el("div", { class: "grid" },
        card("Froid", scatter(rows, "temp_c", "error_pts", "température (°C)", "erreur (pts)")),
        card("Vent", scatter(rows, "wind_mps", "error_pts", "vent moyen (m/s)", "erreur (pts)")),
        card("Vitesse", scatter(rows, "speed_kmh", "error_pts", "vitesse moyenne (km/h)", "erreur (pts)")),
        card("Relief", scatter(rows, "climb_m", "error_pts", "dénivelé positif (m)", "erreur (pts)")),
        card("Consommation et vitesse", scatter(rows, "speed_kmh", "wh_per_km", "vitesse moyenne (km/h)", "consommation (Wh/km)")),
        card("Consommation et froid", scatter(rows, "temp_c", "wh_per_km", "température (°C)", "consommation (Wh/km)"))),
      card("Par type de trajet (vitesse moyenne)", exports("/v1/analysis/trip-types", "types"), table(types, [{ label: "Type", key: "band" },
        { label: "Trajets", key: "trips", num: true, d: 0 }, { label: "km", key: "km", num: true, d: 0 },
        { label: "Wh/km", key: "wh_per_km", num: true, d: 0 }, { label: "Erreur moy.", render: (r) => errPill(r.mean_error_pts) }])),
      card("Trajets", exports("/v1/analysis/conditions", "conditions"), table(rows, [{ label: "Départ", render: (r) => fmtDate(r.start_ms) },
        { label: "°C", key: "temp_c", num: true }, { label: "Vent", key: "wind_mps", num: true }, { label: "km/h", key: "speed_kmh", num: true, d: 0 },
        { label: "D+", key: "climb_m", num: true, d: 0 }, { label: "km", key: "distance_km", num: true }, { label: "Wh/km", key: "wh_per_km", num: true, d: 0 },
        { label: "Erreur", render: (r) => errPill(r.error_pts) }], (r) => go("#/t/" + esc(r.trip))))];
  }

  async function obdScreen() {
    const d = await api("/v1/analysis/obd");
    return [el("h1", { text: "Diagnostic de la connexion OBD2" }),
      el("div", { class: "grid" }, card("Liaison (arrêt / roulage)", table(d.links, obdLinkCols)), card("Signaux", table(d.signals, obdSigCols)))];
  }

  async function versionsScreen() {
    const rows = await api("/v1/analysis/versions");
    return [el("h1", { text: "Comparaison des versions" }),
      card(null, exports("/v1/analysis/versions", "versions"), table(rows, [{ label: "Version", key: "app_version" }, { label: "Commit", key: "commit" },
        { label: "Sessions", key: "sessions", num: true, d: 0 }, { label: "Crashs", key: "crashes", num: true, d: 0 },
        { label: "Crashs / session", key: "crashes_per_session", num: true, d: 2 }, { label: "Erreurs", key: "errors", num: true, d: 0 },
        { label: "Connexions AA", key: "aa_connections", num: true, d: 0 }, { label: "Trajets mesurés", key: "trips", num: true, d: 0 },
        { label: "Erreur moy.", render: (r) => errPill(r.mean_error_pts) }, { label: "|Erreur| moy.", key: "mean_abs_error_pts", num: true, d: 2 }]))];
  }

  async function showReport(path) {
    const md = await api(path);
    main.replaceChildren(el("div", { class: "row" }, el("button", { class: "ghost", text: "← Retour", onclick: () => history.back() }),
      el("button", { class: "ghost", text: "Copier", onclick: () => navigator.clipboard.writeText(md) }),
      el("button", { class: "ghost", text: "Télécharger .md", onclick: () => download(path, "rapport-voltnav.md") })),
      card(null, el("pre", { class: "report", text: md })));
  }

  // ---------- routing ----------
  function go(h) { location.hash = h; }
  const routes = [
    [/^#?\/?$/, overview], [/^#\/trips$/, trips], [/^#\/energy$/, energyScreen], [/^#\/errors$/, errors],
    [/^#\/crashes$/, crashes], [/^#\/perf$/, perf], [/^#\/obd$/, obdScreen], [/^#\/versions$/, versionsScreen],
    [/^#\/trend$/, trend], [/^#\/conditions$/, conditionsScreen],
    [/^#\/s\/(.+)$/, (m) => sessionView(decodeURIComponent(m[1]))], [/^#\/t\/(.+)$/, (m) => tripView(decodeURIComponent(m[1]))],
    [/^#\/cr\/([^/]+)\/(.+)$/, (m) => crashReport(decodeURIComponent(m[1]), decodeURIComponent(m[2]))],
  ];
  async function render() {
    if (!token) return askToken();
    const h = location.hash || "#/";
    for (const a of document.querySelectorAll("nav a")) a.classList.toggle("on", a.getAttribute("href") === h);
    for (const [re, fn] of routes) {
      const m = h.match(re);
      if (!m) continue;
      main.replaceChildren(el("div", { class: "empty", text: "Chargement…" }));
      const banner = dataClass === "real" ? [] : [el("p", { class: "banner", text: "Affichage de données " + ({ emulator: "d'émulateur", synthetic: "synthétiques", all: "réelles, d'émulateur et synthétiques mélangées" }[dataClass] || dataClass) + " : ce ne sont pas (toutes) des essais réels." })];
      try { main.replaceChildren(...banner, ...[].concat(await fn(m))); } catch (e) { if (e.message !== "auth") main.replaceChildren(el("p", { class: "error", text: "Erreur : " + e.message })); }
      return;
    }
    main.replaceChildren(el("p", { class: "empty", text: "Page inconnue." }));
  }

  function askToken(msg) {
    const d = document.getElementById("login"), err = document.getElementById("loginError");
    err.hidden = !msg; err.textContent = msg || "";
    if (!d.open) d.showModal();
  }
  document.getElementById("loginForm").addEventListener("submit", async (ev) => {
    ev.preventDefault();
    token = document.getElementById("token").value.trim();
    try {
      me = await api("/v1/me");
      if (me.role === "device") { token = ""; askToken("Jeton d'appareil : utilisez un jeton lecteur ou administrateur."); return; }
      sessionStorage.setItem("voltTelemetryToken", token);
      document.getElementById("login").close(); render();
    } catch (e) { /* askToken already shown */ }
  });
  document.getElementById("logout").onclick = () => { sessionStorage.removeItem("voltTelemetryToken"); token = ""; me = null; askToken(); };
  const dataSel = document.getElementById("dataClass");
  dataSel.value = dataClass;
  dataSel.onchange = () => { dataClass = dataSel.value; sessionStorage.setItem("voltTelemetryData", dataClass); render(); };
  document.getElementById("report").onclick = () => token && showReport("/v1/report.md");
  window.addEventListener("hashchange", render);
  (async () => { if (token) { try { me = await api("/v1/me"); } catch (e) { return; } } render(); })();
})();
