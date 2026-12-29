import Toybox.Activity;
import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.System;
import Toybox.Time;
import Toybox.WatchUi;

//! The map screen. compute() receives the Run activity's own GPS fix once a
//! second; this app never switches on GPS, the backlight or the radio itself.
class PathField extends WatchUi.DataField {
    const RADII = [40.0, 80.0, 150.0, 300.0, 700.0] as Array<Float>;   // metres shown around the runner
    const START_ZOOM = 2;
    const PICK_MS = 20000;
    const TOP = 100;
    const BOTTOM = 84;
    const TRAIL = 400;      // recorded points shown on top of a map

    var route as Route?;
    var nav as Nav?;
    var rec as Recorder;
    var unread as String?;  // name of the chosen route while its points cannot be read
    private var _map as MapLayer?;
    private var _rev as Number = -1;
    private var _reversed as Boolean = false;
    private var _headingUp as Boolean = true;
    private var _simple as Boolean = false;

    private var _fix as Boolean = false;
    private var _missed as Number = 0;
    private var _x as Float = 0.0;
    private var _y as Float = 0.0;
    private var _rx as Float = 0.0;       // the same place, from the origin of the recording
    private var _ry as Float = 0.0;
    private var _course as Course = new Course();
    private var _speed as Float = 0.0;
    private var _pace as Float = 0.0;     // smoothed speed

    private var _running as Boolean = false;
    private var _begun as Boolean = false;
    private var _picking as Boolean = true;
    private var _menu as Boolean = false;
    private var _pickEnd as Number = 0;
    var free as Boolean = false;           // the runner goes their own way: no guiding
    private var _keep as Boolean = false;  // save this run as a route
    var zoom as Number = START_ZOOM;       // index in RADII
    private var _visible as Boolean = false;
    private var _alerted as Number = -1;
    private var _stage as Number = 0;
    private var _w as Number = 390;
    private var _h as Number = 390;

    // Cached map picture; redrawn only after a visible change.
    private var _buf as Graphics.BufferedBitmapReference?;
    private var _cam as Camera?;
    private var _camH as Float = 0.0;
    private var _camZoom as Number = -1;
    private var _camState as Number = -1;
    var renders as Number = 0;

    function initialize() {
        DataField.initialize();
        rec = new Recorder();
        syncStore();
    }

    function onShow() as Void { _visible = true; syncStore(); }
    function onHide() as Void { _visible = false; }

    // ---- Activity events ------------------------------------------------

    function onTimerStart() as Void {
        syncStore();
        _running = true;
        if (!_begun) {
            _begun = true;
            openPicker();
        }
    }
    function onTimerResume() as Void { _running = true; }
    function onTimerPause() as Void { _running = false; }
    function onTimerStop() as Void { _running = false; saveOwnPath(); }
    function onTimerReset() as Void {
        saveOwnPath();
        rec = new Recorder();
        _keep = false;
        _menu = false;
        _running = false;
        _begun = false;
        _picking = true;
        zoom = START_ZOOM;
        load(Store.selected());
    }

    function saveOwnPath() as Void {
        if (!_keep) { return; }
        var t = Time.Gregorian.info(Time.now(), Time.FORMAT_MEDIUM);
        try {
            rec.save("My run " + t.day + " " + t.month + " " + t.hour + ":" + (t.min as Number).format("%02d"));
        } catch (e) {
            // Storage is full: the Run activity itself is unaffected.
        }
    }

    // ---- Routes ----------------------------------------------------------

    //! Picks up changes made by the phone or in the settings menu.
    function syncStore() as Void {
        var rev = Store.rev();
        if (rev == _rev) { return; }
        _rev = rev;
        _headingUp = Store.flag("hup", true);
        _simple = Store.flag("simple", false);
        _camZoom = -1;
        var id = Store.selected();
        var current = route == null ? 0 : (route as Route).id;
        if (!_begun || id != current || Store.flag("rvs", false) != _reversed) { load(id); }
    }

    private function load(id as Number) as Void {
        // Free the old route first so both never sit in memory together.
        route = null;
        nav = null;
        _map = null;
        _camZoom = -1;
        _alerted = -1;
        _fix = false;
        free = false;
        unread = null;
        _course.clear();
        _reversed = Store.flag("rvs", false);
        var e = id == 0 ? null : Store.find(id);
        if (e == null) { return; }
        var raw = Store.bytes("p" + id);
        if (raw == null || raw.size() < 8) {
            unread = e[Store.E_NAME] as String;
            return;
        }
        var r = new Route(e, raw, Store.bytes("t" + id), _reversed);
        var m = new MapLayer();
        m.load(id, e[Store.E_MAPS] as Number);
        route = r;
        nav = new Nav(r);
        _map = m;
    }

    //! Storage sometimes returns nothing for data that is there a little later.
    private function retry() as Void {
        var id = Store.selected();
        var raw = Store.bytes("p" + id);
        if (raw != null && raw.size() >= 8) {
            load(id);
            WatchUi.requestUpdate();
        }
    }

    private function openPicker() as Void {
        _picking = true;
        _pickEnd = System.getTimer() + PICK_MS;
    }

    //! Stops guiding so the runner can take another way, or starts it again.
    private function setFree(on as Boolean) as Void {
        free = on;
        _alerted = -1;
        if (!on && nav != null) { (nav as Nav).resume(); }
        Alerts.good();
    }

    //! Left/right third of the picker: previous/next. Middle: reverse.
    private function pick(step as Number) as Void {
        if (step == 0) {
            if (route == null) { return; }
            Application.Storage.setValue("rvs", !_reversed);
            Store.touch();
        } else {
            var idx = Store.index();
            var n = idx.size() + 1;
            var at = 0;
            var id = Store.selected();
            for (var i = 0; i < idx.size(); i++) {
                if ((idx[i] as Array)[Store.E_ID] == id) { at = i + 1; }
            }
            at = (at + step + n) % n;
            Store.select(at == 0 ? 0 : (idx[at - 1] as Array)[Store.E_ID] as Number);
        }
        syncStore();
    }

    function tapped(x as Number, y as Number) as Boolean {
        if (_h < 240) { return false; }
        if (_menu) {
            _menu = false;
            if (y < _h / 3) { setFree(!free); }
            else if (y < _h * 2 / 3) { openPicker(); }
        } else if (_picking) {
            if (_begun) { _pickEnd = System.getTimer() + PICK_MS; }
            if (_begun && y > _h - 80) { _picking = false; }
            else { pick(x < _w / 3 ? -1 : (x > _w * 2 / 3 ? 1 : 0)); }
        } else if (y < TOP) {
            openPicker();
            if (route != null) { _picking = false; _menu = true; }
        } else {
            // Left half of the map: farther. Right half: closer.
            var z = zoom + (x < _w / 2 ? 1 : -1);
            if (z >= 0 && z < RADII.size()) { zoom = z; }
        }
        WatchUi.requestUpdate();
        return true;
    }

    // ---- Once a second ---------------------------------------------------

    function compute(info as Activity.Info) as Void {
        if (unread != null) { retry(); }
        if (_begun && (_picking || _menu) && System.getTimer() - _pickEnd > 0) { _picking = false; _menu = false; }
        var loc = info.currentLocation;
        var q = info.currentLocationAccuracy;
        if (loc == null || (q != null && q < Position.QUALITY_POOR)) {
            // Say so when GPS is gone, instead of showing an old position.
            _missed++;
            if (_missed > 10) { _fix = false; }
            return;
        }
        _missed = 0;
        _speed = info.currentSpeed != null ? info.currentSpeed as Float : 0.0;
        _pace = _speed < 0.5 || _pace < 0.5 ? _speed : (_pace * 0.7 + _speed * 0.3).toFloat();
        var deg = loc.toDegrees();
        moved(deg[0].toDouble(), deg[1].toDouble(), q == null || q >= Position.QUALITY_USABLE);
    }

    function moved(lat as Double, lon as Double, good as Boolean) as Void {
        var n = nav;
        // Always recorded, so that a route changed on the way is saved from its start.
        if (_running && good) {
            rec.add(lat, lon);
            if (free || (n == null && !_picking)) { _keep = true; }
        }
        if (rec.started()) {
            _rx = Geo.toX(lon, rec.lat0, rec.lon0);
            _ry = Geo.toY(lat, rec.lat0);
        }
        _fix = true;
        // Standing still, GPS wanders in all directions.
        var moving = _speed > 0.5;
        if (n == null) {
            _x = _rx;
            _y = _ry;
            _course.update(_x, _y, moving, null);
            return;
        }
        _x = Geo.toX(lon, n.route.lat0, n.route.lon0);
        _y = Geo.toY(lat, n.route.lat0);
        if (free) {
            _course.update(_x, _y, moving, null);
            return;
        }
        var before = n.state;
        n.update(_x, _y);
        _course.update(_x, _y, moving, n.state == Nav.ON && n.dist < 15 ? n.direction() : null);
        if (_running) { announce(n, before); }
    }

    private function announce(n as Nav, before as Number) as Void {
        if (n.state != before) {
            if (n.state == Nav.OFF) {
                Alerts.offRoute();
                notice(99, "Off route", Ui.ALERT);
            } else if (n.state == Nav.DONE) {
                Alerts.finish();
                notice(99, "Route complete", Ui.GOOD);
            } else if (n.state == Nav.ON) {
                Alerts.good();
            }
            return;
        }
        if (n.state != Nav.ON || n.turnAt < 0) { return; }
        if (n.turnAt != _alerted) { _alerted = n.turnAt; _stage = 0; }
        var d = n.toTurn();
        var lead = _speed * 15 > 40 ? _speed * 15 : 40;
        if (_stage < 2 && d <= 12) {
            _stage = 2;
            Alerts.turn(n.turnType);
        } else if (_stage == 0 && d <= lead) {
            _stage = 1;
            Alerts.turn(n.turnType);
            notice(n.turnType, Turn.name(n.turnType) + " " + Ui.distance(d), Ui.ROUTE);
        }
    }

    //! Only needed while another Run screen is in front.
    private function notice(type as Number, text as String, color as Number) as Void {
        if (_visible) { return; }
        try { showAlert(new NoticeView(type, text, color)); } catch (e) { }
    }

    // ---- Drawing -----------------------------------------------------------

    function onUpdate(dc as Dc) as Void {
        _w = dc.getWidth();
        _h = dc.getHeight();
        dc.setColor(Ui.WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        dc.setAntiAlias(true);
        if (_h < 240 || _w < 240) { drawCompact(dc); }
        else if (_menu) { drawMenu(dc); }
        else if (_picking) { drawPicker(dc); }
        else {
            drawWorld(dc);
            drawBands(dc);
        }
    }

    private function drawWorld(dc as Dc) as Void {
        if (!_fix) { return; }
        var up = _headingUp ? _course.shown : 0.0;
        var scale = (_w / 2) / RADII[zoom];
        var own = nav == null || free;
        var state = own ? 100 + rec.pts.size() : (nav as Nav).state;
        var cam = _cam;
        var stale = cam == null || zoom != _camZoom || state != _camState
            || Geo.turn(_camH, up).abs() > 0.06;
        if (!stale) {
            var dx = (_x - (cam as Camera).x) * scale;
            var dy = (_y - (cam as Camera).y) * scale;
            // Close up, a second of running is many pixels: let the marker move further.
            stale = dx * dx + dy * dy > (scale > 2 ? 200 : 36);
        }
        var buf = buffer();
        if (stale || buf == null) {
            cam = new Camera(_x, _y, scale, up, _w / 2, TOP + (_h - TOP - BOTTOM) * 6 / 10, _w, _h);
            _cam = cam;
            _camH = up;
            _camZoom = zoom;
            _camState = state;
            renders++;
            var t = buf == null ? dc : buf.getDc();
            t.setColor(Ui.WHITE, Graphics.COLOR_BLACK);
            t.clear();
            t.setAntiAlias(true);
            var r = route;
            var from = !own || r == null || rec.pts.size() < TRAIL ? 0 : rec.pts.size() - TRAIL;
            if (_map != null && r != null) {
                (_map as MapLayer).draw(t, cam, _simple, pointsInView(cam as Camera, r) + (own ? rec.pts.size() - from : 0));
            }
            if (!own) { drawRoute(t, cam as Camera, r as Route, nav as Nav); }
            else {
                if (r != null) {
                    t.setPenWidth(5);
                    Ui.color(t, Ui.PASSED);
                    drawSpan(t, cam as Camera, r, 0, r.size() - 1);
                }
                drawTrail(t, new Camera(_rx, _ry, scale, up, (cam as Camera).sx, (cam as Camera).sy, _w, _h), from);
            }
        }
        if (buf != null) { dc.drawBitmap(0, 0, buf); }
        zoomMark(dc, 26, false, zoom < RADII.size() - 1);
        zoomMark(dc, _w - 26, true, zoom > 0);
        // The marker keeps moving on the cached picture between redraws.
        var c = cam as Camera;
        var mx = c.atX(_x, _y);
        var my = c.atY(_x, _y);
        Ui.color(dc, 0x000000);
        dc.fillCircle(mx, my, 19);
        Ui.color(dc, Ui.WHITE);
        Ui.pointer(dc, mx, my, 16, _course.shown - _camH);
    }

    //! Shows where to tap; grey when there is no further level.
    private function zoomMark(dc as Dc, x as Number, plus as Boolean, on as Boolean) as Void {
        var y = _h / 2;
        Ui.color(dc, 0x000000);
        dc.fillCircle(x, y, 20);
        Ui.color(dc, on ? Ui.WHITE : 0x505050);
        dc.setPenWidth(4);
        dc.drawLine(x - 9, y, x + 9, y);
        if (plus) { dc.drawLine(x, y - 9, x, y + 9); }
    }

    private function buffer() as Graphics.BufferedBitmap? {
        var ref = _buf;
        var b = ref == null ? null : ref.get();
        if (b == null || b.getWidth() != _w || b.getHeight() != _h) {
            try {
                ref = Graphics.createBufferedBitmap({ :width => _w, :height => _h }) as Graphics.BufferedBitmapReference;
                b = ref.get();
            } catch (e) {
                return null;     // graphics memory is busy: draw directly
            }
            _buf = ref;
            _camZoom = -1;
            _cam = null;
        }
        return b as Graphics.BufferedBitmap?;
    }

    private function drawRoute(dc as Dc, cam as Camera, r as Route, n as Nav) as Void {
        dc.setPenWidth(7);
        var split = n.state == Nav.SEEK ? 0 : n.seg;
        if (n.state == Nav.DONE) { split = r.size() - 1; }
        if (split > 0) {
            Ui.color(dc, Ui.PASSED);
            drawSpan(dc, cam, r, 0, split);
        }
        Ui.color(dc, Ui.ROUTE);
        drawSpan(dc, cam, r, split, r.size() - 1);
        if (n.state == Nav.ON) {
            // Dim the part of the current segment that is already behind.
            var p = r.pts[split];
            Ui.color(dc, Ui.PASSED);
            dc.drawLine(cam.atX(Geo.px(p), Geo.py(p)), cam.atY(Geo.px(p), Geo.py(p)),
                cam.atX(n.nearX, n.nearY), cam.atY(n.nearX, n.nearY));
        }
        if (n.state == Nav.SEEK || n.state == Nav.ON) {
            var gap = 62 / cam.scale;
            Ui.color(dc, Ui.WHITE);
            chevrons(dc, cam, r, split, n.along + gap, gap, 4);
        }
        if (n.state == Nav.OFF || n.state == Nav.SEEK) {
            dc.setPenWidth(3);
            Ui.color(dc, Ui.ALERT);
            dc.drawLine(cam.atX(_x, _y), cam.atY(_x, _y), cam.atX(n.nearX, n.nearY), cam.atY(n.nearX, n.nearY));
        }
        var end = r.pts[r.size() - 1];
        ring(dc, cam.atX(Geo.px(end), Geo.py(end)), cam.atY(Geo.px(end), Geo.py(end)), Ui.WHITE);
    }

    private function ring(dc as Dc, x as Float, y as Float, color as Number) as Void {
        if (x < -20 || y < -20 || x > _w + 20 || y > _h + 20) { return; }
        Ui.color(dc, 0x000000);
        dc.fillCircle(x, y, 10);
        Ui.color(dc, color);
        dc.fillCircle(x, y, 7);
    }

    private function inView(cam as Camera, lo as Number, hi as Number) as Boolean {
        return Geo.px(lo) <= cam.midX + cam.radius && Geo.px(hi) >= cam.midX - cam.radius
            && Geo.py(lo) <= cam.midY + cam.radius && Geo.py(hi) >= cam.midY - cam.radius;
    }

    //! How many route points drawSpan will draw, counted in whole blocks.
    private function pointsInView(cam as Camera, r as Route) as Number {
        var n = 0;
        for (var i = 0; i < r.boxes.size(); i += 2) {
            if (inView(cam, r.boxes[i], r.boxes[i + 1])) { n += r.BLOCK; }
        }
        return n;
    }

    //! Route points from..to, skipping blocks outside the visible circle.
    private function drawSpan(dc as Dc, cam as Camera, r as Route, from as Number, to as Number) as Void {
        var c = cam.c;
        var s = cam.s;
        var ox = cam.atX(0, 0);
        var oy = cam.atY(0, 0);
        var i = from;
        while (i < to) {
            var b = i / r.BLOCK;
            var stop = (b + 1) * r.BLOCK;
            if (stop > to) { stop = to; }
            var lo = r.boxes[2 * b];
            var hi = r.boxes[2 * b + 1];
            if (!inView(cam, lo, hi)) {
                i = stop;
                continue;
            }
            var p = r.pts[i];
            var x = p >> 16;
            var y = (p << 16) >> 16;
            var ax = ox + x * c - y * s;
            var ay = oy - x * s - y * c;
            while (i < stop) {
                i++;
                p = r.pts[i];
                x = p >> 16;
                y = (p << 16) >> 16;
                var bx = ox + x * c - y * s;
                var by = oy - x * s - y * c;
                dc.drawLine(ax, ay, bx, by);
                ax = bx;
                ay = by;
            }
        }
    }

    //! Direction marks at fixed distances along the route.
    private function chevrons(dc as Dc, cam as Camera, r as Route, seg as Number, at as Float, gap as Float, count as Number) as Void {
        var last = r.size() - 2;
        for (var i = seg; i <= last && count > 0; i++) {
            while (count > 0 && r.cum[i + 1] >= at) {
                var l = r.cum[i + 1] - r.cum[i];
                var f = l > 0 ? (at - r.cum[i]) / l : 0.0;
                var p = r.pts[i];
                var q = r.pts[i + 1];
                var dx = Geo.px(q) - Geo.px(p);
                var dy = Geo.py(q) - Geo.py(p);
                var x = Geo.px(p) + f * dx;
                var y = Geo.py(p) + f * dy;
                var a = Math.atan2(cam.atX(x + dx, y + dy) - cam.atX(x, y), cam.atY(x, y) - cam.atY(x + dx, y + dy));
                Ui.chevron(dc, cam.atX(x, y), cam.atY(x, y), 9, a.toFloat());
                at += gap;
                count--;
            }
        }
    }

    //! The recorded run from point "from" to the runner.
    private function drawTrail(dc as Dc, cam as Camera, from as Number) as Void {
        var p = rec.pts;
        if (p.size() == 0) { return; }
        var c = cam.c;
        var s = cam.s;
        var ox = cam.atX(0, 0);
        var oy = cam.atY(0, 0);
        dc.setPenWidth(6);
        Ui.color(dc, Ui.ROUTE);
        var ax = cam.atX(Geo.px(p[from]), Geo.py(p[from]));
        var ay = cam.atY(Geo.px(p[from]), Geo.py(p[from]));
        for (var i = from + 1; i < p.size(); i++) {
            var x = p[i] >> 16;
            var y = (p[i] << 16) >> 16;
            var bx = ox + x * c - y * s;
            var by = oy - x * s - y * c;
            dc.drawLine(ax, ay, bx, by);
            ax = bx;
            ay = by;
        }
        dc.drawLine(ax, ay, cam.atX(_rx, _ry), cam.atY(_rx, _ry));
        if (from == 0) { ring(dc, cam.atX(0, 0), cam.atY(0, 0), Ui.GOOD); }
    }

    //! Shown after a tap on the top of the map: three large rows.
    private function drawMenu(dc as Dc) as Void {
        var cx = _w / 2;
        var row = _h / 3;
        var mid = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        Ui.color(dc, 0x404040);
        dc.setPenWidth(2);
        dc.drawLine(0, row, _w, row);
        dc.drawLine(0, 2 * row, _w, 2 * row);
        Ui.color(dc, Ui.ROUTE);
        dc.drawText(cx, 58, Graphics.FONT_SMALL, free ? "Follow route" : "Change route", mid);
        Ui.color(dc, Ui.WHITE);
        dc.drawText(cx, row + 45, Graphics.FONT_SMALL, "Other route", mid);
        dc.drawText(cx, 2 * row + 52, Graphics.FONT_SMALL, "Back to map", mid);
        Ui.color(dc, Ui.DIM);
        dc.drawText(cx, 96, Graphics.FONT_XTINY, free ? "Shows turns again" : "Go and record my way", mid);
        dc.drawText(cx, row + 85, Graphics.FONT_XTINY, "Or a new path", mid);
    }

    //! Instruction on top, pace and distance at the bottom.
    private function drawBands(dc as Dc) as Void {
        var n = nav;
        var bad = n != null && _fix && !free && n.state == Nav.OFF;
        dc.setColor(bad ? 0x8A1008 : 0x000000, bad ? 0x8A1008 : 0x000000);
        dc.fillRectangle(0, 0, _w, TOP);
        Ui.color(dc, 0x000000);
        dc.fillRectangle(0, _h - BOTTOM, _w, BOTTOM);
        var mid = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        Ui.color(dc, Ui.WHITE);
        var cx = _w / 2;
        // Three dots: tap here for the menu.
        for (var i = -1; i <= 1; i++) { dc.fillCircle(cx + 14 * i, 18, 3); }
        if (!_fix) {
            dc.drawText(cx, 62, Graphics.FONT_SMALL, "Waiting for GPS", mid);
            return;
        }
        dc.drawText(cx, _h - 60, Graphics.FONT_MEDIUM, Ui.pace(_pace), mid);
        if (n == null || free) {
            dc.drawText(cx, _h - 24, Graphics.FONT_XTINY, Ui.distance(rec.length), mid);
            dc.drawText(cx, 62, Graphics.FONT_MEDIUM, unread != null ? "No route" : (n == null ? "New path" : "My way"), mid);
            return;
        }
        dc.drawText(cx, _h - 24, Graphics.FONT_XTINY, Ui.distance(n.remaining()) + " left", mid);
        if (n.state == Nav.DONE) {
            dc.drawText(cx, 62, Graphics.FONT_MEDIUM, "Finished", mid);
        } else {
            instruction(dc, n, cx, 62, 24, Graphics.FONT_MEDIUM);
        }
    }

    //! Icon and distance side by side, centred on (cx, y).
    private function instruction(dc as Dc, n as Nav, cx as Number, y as Number, r as Number, font as Graphics.FontDefinition) as Void {
        var lost = n.state == Nav.OFF || n.state == Nav.SEEK;
        var turn = n.turnAt >= 0;
        var text = Ui.distance(lost ? n.dist : (turn ? n.toTurn() : n.remaining()));
        var tw = dc.getTextWidthInPixels(text, font);
        var left = cx - (tw + 2 * r + 14) / 2;
        Ui.color(dc, lost ? Ui.WHITE : Ui.ROUTE);
        if (lost) {
            var a = Math.atan2(n.nearX - _x, n.nearY - _y).toFloat();
            Ui.pointer(dc, left + r, y, r, a - _course.shown);
        } else {
            Ui.turnIcon(dc, left + r, y, r, turn ? n.turnType : Turn.NONE);
        }
        Ui.color(dc, Ui.WHITE);
        dc.drawText(left + 2 * r + 14, y, font, text, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! Shared Run screen: only the next instruction fits.
    private function drawCompact(dc as Dc) as Void {
        var n = nav;
        var cx = _w / 2;
        var cy = _h / 2;
        var mid = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        if (n == null || free) { dc.drawText(cx, cy, Graphics.FONT_SMALL, Ui.distance(rec.length), mid); }
        else if (!_fix) { dc.drawText(cx, cy, Graphics.FONT_SMALL, "No GPS", mid); }
        else if (n.state == Nav.DONE) { dc.drawText(cx, cy, Graphics.FONT_SMALL, "Finished", mid); }
        else {
            if (n.state == Nav.OFF) {
                dc.setColor(0x8A1008, 0x8A1008);
                dc.clear();
            }
            instruction(dc, n, cx, cy, 20, Graphics.FONT_MEDIUM);
        }
    }

    //! Route chooser with a preview of the whole route.
    private function drawPicker(dc as Dc) as Void {
        var cx = _w / 2;
        var mid = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var r = route;
        if (unread != null) {
            Ui.color(dc, Ui.WHITE);
            Ui.fit(dc, cx, 48, Graphics.FONT_SMALL, unread as String, 220);
            Ui.color(dc, Ui.DIM);
            dc.drawText(cx, _h / 2 - 20, Graphics.FONT_XTINY, "Cannot open this route", mid);
            dc.drawText(cx, _h / 2 + 20, Graphics.FONT_XTINY, "Trying again...", mid);
        } else if (r == null) {
            Ui.color(dc, Ui.ROUTE);
            dc.setPenWidth(6);
            dc.drawLine(cx, _h / 2 - 28, cx, _h / 2 + 28);
            dc.drawLine(cx - 28, _h / 2, cx + 28, _h / 2);
            Ui.color(dc, Ui.WHITE);
            dc.drawText(cx, 70, Graphics.FONT_MEDIUM, "New path", mid);
            Ui.color(dc, Ui.DIM);
            dc.drawText(cx, _h - 104, Graphics.FONT_XTINY, "Saves this run as a route", mid);
        } else {
            var x0 = 32767; var y0 = 32767; var x1 = -32768; var y1 = -32768;
            for (var i = 0; i < r.boxes.size(); i += 2) {
                var lo = r.boxes[i];
                var hi = r.boxes[i + 1];
                if (Geo.px(lo) < x0) { x0 = Geo.px(lo); }
                if (Geo.py(lo) < y0) { y0 = Geo.py(lo); }
                if (Geo.px(hi) > x1) { x1 = Geo.px(hi); }
                if (Geo.py(hi) > y1) { y1 = Geo.py(hi); }
            }
            var span = x1 - x0 > y1 - y0 ? x1 - x0 : y1 - y0;
            if (span < 50) { span = 50; }
            var cam = new Camera((x0 + x1) / 2.0, (y0 + y1) / 2.0, 165.0 / span, 0.0, cx, _h / 2, _w, _h);
            dc.setPenWidth(5);
            Ui.color(dc, Ui.ROUTE);
            drawSpan(dc, cam, r, 0, r.size() - 1);
            Ui.color(dc, Ui.WHITE);
            chevrons(dc, cam, r, 0, r.total / 8, r.total / 4, 4);
            ring(dc, cam.atX(Geo.px(r.pts[0]), Geo.py(r.pts[0])), cam.atY(Geo.px(r.pts[0]), Geo.py(r.pts[0])), Ui.GOOD);
            Ui.color(dc, Ui.WHITE);
            Ui.fit(dc, cx, 48, Graphics.FONT_SMALL, r.name, 220);
            Ui.color(dc, Ui.DIM);
            var info = Ui.distance(r.total) + (_reversed ? "  reversed" : "");
            if (_fix && nav != null && (nav as Nav).state == Nav.SEEK) { info = "Start " + Ui.distance((nav as Nav).dist) + " away"; }
            dc.drawText(cx, 84, Graphics.FONT_XTINY, info, mid);
        }
        Ui.color(dc, Ui.DIM);
        Ui.chevron(dc, 28, _h / 2, 16, -1.571);
        Ui.chevron(dc, _w - 28, _h / 2, 16, 1.571);
        Ui.color(dc, _begun ? Ui.GOOD : Ui.DIM);
        dc.drawText(cx, _h - 52, Graphics.FONT_XTINY, _begun ? "Tap here to go" : (r == null ? "Start your run" : "Tap map to reverse"), mid);
    }
}
