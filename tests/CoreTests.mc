import Toybox.Activity;
import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.StringUtil;
import Toybox.System;
import Toybox.Test;

module T {
    //! Builds a route from x, y pairs in metres.
    function raw(xy as Array<Number>) as ByteArray {
        var b = new [xy.size() * 2]b;
        for (var i = 0; i < xy.size(); i++) {
            b[i * 2] = (xy[i] >> 8) & 0xFF;
            b[i * 2 + 1] = xy[i] & 0xFF;
        }
        return b;
    }
    function route(xy as Array<Number>, turns as ByteArray?, rev as Boolean) as Route {
        return new Route([1, "T", 0, 523600000, 48700000, 0, false], raw(xy), turns, rev);
    }
    function b64(b as ByteArray) as String {
        return StringUtil.convertEncodedString(b, {
            :fromRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY,
            :toRepresentation => StringUtil.REPRESENTATION_STRING_BASE64 }) as String;
    }
    function header(id as Number, maps as Number) as Dictionary {
        return { "t" => "route", "v" => 1, "id" => id, "name" => "Test", "len" => 100, "lat" => 1, "lon" => 2,
            "pts" => b64(raw([0, 0, 100, 0])), "turns" => "", "maps" => maps };
    }
    function near(a as Numeric, b as Numeric, tol as Numeric) as Boolean { return (a - b).abs() <= tol; }
    function ok(d as Dictionary) as Boolean { return d["ok"] == true; }
    //! Runs along the route at 3 m/s; returns seconds not in state ON.
    function run(n as Nav, r as Route, offset as Float) as Number {
        var lost = 0;
        var i = 0;
        for (var a = 0.0; a < r.total && n.state != Nav.DONE; a += 3) {
            while (r.cum[i + 1] < a) { i++; }
            var f = (a - r.cum[i]) / (r.cum[i + 1] - r.cum[i]);
            var x = Geo.px(r.pts[i]) + f * (Geo.px(r.pts[i + 1]) - Geo.px(r.pts[i]));
            var y = Geo.py(r.pts[i]) + f * (Geo.py(r.pts[i + 1]) - Geo.py(r.pts[i]));
            n.update((x + offset).toFloat(), (y + offset).toFloat());
            if (n.state == Nav.DONE) { break; }
            if (n.state != Nav.ON) { lost++; }
            else if (!near(n.along, a, 25)) { lost += 1000; }
        }
        return lost;
    }
}

(:test) function packKeepsSigns(l as Logger) as Boolean {
    var v = [0, 1, -1, 32000, -32000, 250, -250] as Array<Number>;
    for (var i = 0; i < v.size(); i++) {
        for (var j = 0; j < v.size(); j++) {
            var p = Geo.pack(v[i], v[j]);
            if (Geo.px(p) != v[i] || Geo.py(p) != v[j]) { return false; }
        }
    }
    return true;
}

(:test) function transferIsAtomic(l as Logger) as Boolean {
    Application.Storage.clearValues();
    Test.assert(T.ok(Receiver.handle(T.header(7, 2))));
    Test.assert(Store.find(7) == null);
    Test.assert(T.ok(Receiver.handle({ "t" => "map", "id" => 7, "i" => 0, "d" => T.b64([1, 2]b) })));
    Test.assert(!T.ok(Receiver.handle({ "t" => "end", "id" => 7 })));       // part 1 missing
    Test.assert(Store.find(7) == null);
    Test.assert(!T.ok(Receiver.handle({ "t" => "map", "id" => 8, "i" => 1, "d" => T.b64([1]b) })));
    Test.assert(T.ok(Receiver.handle({ "t" => "map", "id" => 7, "i" => 1, "d" => T.b64([3]b) })));
    Application.Storage.setValue("rvs", true);                              // left over from another route
    Test.assert(T.ok(Receiver.handle({ "t" => "end", "id" => 7 })));
    Test.assert(!Store.flag("rvs", true));
    Test.assert(Store.find(7) != null && Store.selected() == 7);
    Test.assert((Store.bytes("m7_1") as ByteArray)[0] == 3 && Application.Storage.getValue("n1") == null);
    // Sending it again without a map removes the old map parts.
    Receiver.handle(T.header(7, 0));
    Test.assert(T.ok(Receiver.handle({ "t" => "end", "id" => 7, "sel" => false })));
    Test.assert(Store.index().size() == 1 && Store.bytes("m7_0") == null);
    Test.assert((Receiver.handle({ "t" => "list" })["routes"] as Array).size() == 1);
    Test.assert(T.ok(Receiver.handle({ "t" => "del", "id" => 7 })));
    return Store.index().size() == 0 && Store.selected() == 0 && Store.bytes("p7") == null;
}

(:test) function badMessagesAreRefused(l as Logger) as Boolean {
    Application.Storage.clearValues();
    var bad = [null, 5, "x", {}, { "t" => "route" }, { "t" => "route", "id" => "a" }, { "t" => 3, "id" => 3 },
        { "t" => "route", "id" => 3, "v" => 9 }, { "t" => "route", "id" => 3, "v" => 1, "name" => 4 },
        { "t" => "end", "id" => 3 }, { "t" => "sel", "id" => 3 }, { "t" => "map", "id" => 3, "i" => 0, "d" => "AA==" }] as Array;
    for (var i = 0; i < bad.size(); i++) {
        if (T.ok(Receiver.handle(bad[i]))) { l.debug("accepted " + i); return false; }
    }
    var h = T.header(3, 0);
    h["pts"] = "not base64 !!";
    return !T.ok(Receiver.handle(h)) && Store.index().size() == 0;
}

(:test) function storeKeepsNewestRoutes(l as Logger) as Boolean {
    Application.Storage.clearValues();
    for (var i = 1; i <= 20; i++) {
        Application.Storage.setValue("p" + i, [0, 0, 0, 0]b);
        Store.publish([i, "R" + i, 1, 0, 0, 0, i <= 8]);
    }
    return Store.index().size() == Store.MAX_ROUTES && Store.find(20) != null
        && Store.find(1) == null && Store.bytes("p1") == null;
}

(:test) function followsOutAndBack(l as Logger) as Boolean {
    var r = T.route([0, 0, 500, 0, 1000, 5, 500, 2, 0, 1], null, false);
    var n = new Nav(r);
    var lost = T.run(n, r, 4.0);
    l.debug("lost " + lost + " state " + n.state + " total " + r.total);
    return lost == 0 && n.state == Nav.DONE;
}

(:test) function followsLoopFromSharedStart(l as Logger) as Boolean {
    var xy = [0, 0, 400, 0, 400, 400, 0, 400, 0, 0] as Array<Number>;
    var r = T.route(xy, null, false);
    var n = new Nav(r);
    n.update(2.0, 2.0);
    Test.assert(n.state == Nav.ON && n.along < 10);
    Test.assert(n.turnAt == 1 && n.turnType == -Turn.NORMAL && T.near(n.toTurn(), 398, 3));
    Test.assert(T.run(new Nav(r), r, 0.0) == 0);
    var back = new Nav(T.route(xy, null, true));
    back.update(0.0, 5.0);
    return back.state == Nav.ON && back.turnType == Turn.NORMAL;
}

(:test) function noticesLeavingAndRejoining(l as Logger) as Boolean {
    var r = T.route([0, 0, 1000, 0, 1000, 1000], null, false);
    var n = new Nav(r);
    n.update(100.0, 0.0);
    for (var i = 0; i < 4; i++) { n.update(200.0, 80.0); }
    Test.assert(n.state == Nav.ON);                       // a short GPS jump is not an alarm
    for (var i = 0; i < 3; i++) { n.update(200.0, 80.0); }
    Test.assert(n.state == Nav.OFF && T.near(n.dist, 80, 2) && T.near(n.nearX, 200, 2));
    for (var i = 0; i < 3; i++) { n.update(1005.0, 600.0); }   // short cut, rejoined further on
    return n.state == Nav.ON && T.near(n.along, 1600, 5);
}

(:test) function joinsMidRoute(l as Logger) as Boolean {
    var n = new Nav(T.route([0, 0, 1000, 0, 1000, 1000], null, false));
    n.update(1000.0, 500.0);
    n.update(1000.0, 500.0);
    return n.state == Nav.ON && T.near(n.along, 1500, 5);
}

(:test) function phoneTurnsAreUsedAndMirrored(l as Logger) as Boolean {
    var xy = [0, 0, 100, 0, 200, 0, 300, 0] as Array<Number>;
    var t = [0, 1, 8 + 2, 0, 2, 8 - 1]b;                  // right at point 1, slight left at point 2
    var n = new Nav(T.route(xy, t, false));
    n.update(0.0, 0.0);
    Test.assert(n.turnAt == 1 && n.turnType == 2);
    n.update(110.0, 0.0);
    Test.assert(n.turnAt == 2 && n.turnType == -1);
    n = new Nav(T.route(xy, t, true));
    n.update(300.0, 0.0);
    return n.turnAt == 1 && n.turnType == 1;
}

(:test) function gentleBendsAreNotTurns(l as Logger) as Boolean {
    var xy = [] as Array<Number>;
    for (var i = 0; i <= 18; i++) {
        xy.add((200 * Math.sin(i * 0.0873)).toNumber());
        xy.add((200 - 200 * Math.cos(i * 0.0873)).toNumber());
    }
    var n = new Nav(T.route(xy, null, false));
    n.update(0.0, 0.0);
    return n.state == Nav.ON && n.turnAt == -1;
}

(:test) function recordedRunBecomesRoute(l as Logger) as Boolean {
    Application.Storage.clearValues();
    var rec = new Recorder();
    rec.add(52.36d, 4.87d);
    for (var i = 1; i <= 100; i++) { rec.addXY(i * 3.0, (i % 2).toFloat()); }
    for (var i = 1; i <= 100; i++) { rec.addXY(300.0, i * 3.0); }
    var id = rec.save("Mine");
    var e = Store.find(id) as Array;
    var r = new Route(e, Store.bytes("p" + id) as ByteArray, null, false);
    l.debug("points " + r.size() + " length " + r.total);
    Test.assert(r.size() < 25 && T.near(r.total, 597, 12) && e[Store.E_OWN]);
    Test.assert(rec.save("Mine") == id && Store.index().size() == 1);   // stop, resume, stop
    var n = new Nav(r);
    n.update(0.0, 0.0);
    return n.turnType == -Turn.NORMAL && T.near(n.toTurn(), 300, 12);
}

(:test) function shortRunIsNotSaved(l as Logger) as Boolean {
    var rec = new Recorder();
    rec.add(52.36d, 4.87d);
    rec.addXY(50.0, 0.0);
    return rec.save("x") == 0;
}

(:test) function longRunStaysBounded(l as Logger) as Boolean {
    var rec = new Recorder();
    rec.add(52.36d, 4.87d);
    for (var i = 1; i <= 2500; i++) { rec.addXY((i * 9.0), (i % 2) * 20.0); }
    l.debug("points " + rec.pts.size());
    return rec.pts.size() < 1000 && rec.pts.size() > 300;
}

(:test) function parkRouteLoadsNavigatesAndDraws(l as Logger) as Boolean {
    Application.Storage.clearValues();
    for (var i = 0; i < Bundled.count(); i++) { Test.assert(T.ok(Receiver.handle(Bundled.message(i)))); }
    var id = Store.selected();
    var e = Store.find(id) as Array;
    var r = new Route(e, Store.bytes("p" + id) as ByteArray, null, false);
    var m = new MapLayer();
    m.load(id, e[Store.E_MAPS] as Number);
    var lost = T.run(new Nav(r), r, 3.0);
    l.debug("route " + r.total + " m, cells " + m.cellCount() + ", lost " + lost);
    Test.assert(m.cellCount() > 50 && lost == 0);
    var dc = (Graphics.createBufferedBitmap({ :width => 390, :height => 390 }).get() as Graphics.BufferedBitmap).getDc();
    var most = 0;
    var t0 = System.getTimer();
    for (var i = 0; i < r.size(); i += 10) {
        var used = m.draw(dc, new Camera(Geo.px(r.pts[i]).toFloat(), Geo.py(r.pts[i]).toFloat(), 0.65, 1.0, 195, 240, 390, 390), false, 0);
        if (used > most) { most = used; }
    }
    l.debug("most map points per frame " + most + ", ms " + (System.getTimer() - t0));
    // A little over a budget is possible: a cell or shape is always finished.
    Test.assert(most < m.BUDGET + 100);
    var cam = new Camera(Geo.px(r.pts[0]).toFloat(), Geo.py(r.pts[0]).toFloat(), 1.3, 0.0, 195, 240, 390, 390);
    var simple = m.draw(dc, cam, true, 0);
    var full = m.draw(dc, cam, false, 0);
    l.debug("simple " + simple + ", full " + full);
    return most > 100 && full > simple && simple > 0;
}

//! One cell: green area, lake, building, then a street.
(:test) function simpleMapLeavesOutBuildingsAndParks(l as Logger) as Boolean {
    var m = new MapLayer();
    m.addChunk([0, 0, 0, 0, 0, 26,
        6 << 5 | 3, 0, 0, 90, 0, 90, 90,
        7 << 5 | 3, 0, 0, 0, 90, 90, 90,
        5 << 5 | 3, 10, 10, 20, 10, 20, 20,
        1 << 5 | 2, 0, 0, 250, 250]b);
    var dc = (Graphics.createBufferedBitmap({ :width => 390, :height => 390 }).get() as Graphics.BufferedBitmap).getDc();
    var near = new Camera(50.0, 50.0, 1.3, 0.0, 195, 195, 390, 390);
    var far = new Camera(50.0, 50.0, 0.28, 0.0, 195, 195, 390, 390);
    Test.assertEqual(m.draw(dc, near, false, 0), 19);
    Test.assertEqual(m.draw(dc, near, true, 0), 9);      // lake and street stay
    Test.assertEqual(m.draw(dc, near, false, m.BUDGET - 3), 4);   // a long route comes before areas
    var mid = new Camera(50.0, 50.0, 0.65, 0.0, 195, 195, 390, 390);
    Test.assertEqual(m.draw(dc, mid, false, 0), 14);     // 300 m: no building
    Test.assertEqual(m.draw(dc, far, false, 0), 10);      // 700 m: no small street either
    return true;
}

//! Runs from (x, y) in a direction for some seconds at 3 m/s, with GPS error.
//! Returns the most the map turned away from that direction after the first 24 m.
module Runner {
    var x as Float = 0.0;
    var y as Float = 0.0;
    function go(c as Course, deg as Number, seconds as Number, error as Float, along as Float?) as Float {
        var a = Math.toRadians(deg).toFloat();
        var most = 0.0;
        for (var i = 0; i < seconds; i++) {
            x += 3 * Math.sin(a);
            y += 3 * Math.cos(a);
            c.update((x + error * Math.sin(i * 0.9)).toFloat(), (y + error * Math.cos(i * 0.7)).toFloat(), true, along);
            var off = Math.toDegrees(Geo.turn(a, c.shown)).abs();
            if (i >= 8 && off > most) { most = off; }
        }
        return most.toFloat();
    }
}

(:test) function mapFollowsMovementNotNoise(l as Logger) as Boolean {
    var c = new Course();
    Runner.x = 0.0; Runner.y = 0.0;
    var north = Runner.go(c, 0, 60, 1.5, null);
    var corner = Runner.go(c, 90, 40, 1.5, null);
    var back = Runner.go(c, 270, 40, 1.5, null);
    l.debug("north " + north + ", corner " + corner + ", back " + back);
    Test.assert(north < 15 && corner < 15);
    Test.assert(T.near(Math.toDegrees(Geo.turn(-1.571, c.shown)), 0, 15));
    // On the route the direction of the route is used, whatever the GPS error.
    Runner.go(c, 0, 10, 3.0, 0.0);
    var kept = c.shown;
    Test.assert(Runner.go(c, 0, 60, 3.0, 0.0) < 3 && T.near(kept, c.shown, 0.06));
    // Running against the route, or across it, must not turn the map to the route.
    Test.assert(Runner.go(c, 0, 20, 0.0, 3.1416) < 3);
    Test.assert(Runner.go(c, 0, 20, 0.0, 1.571) < 3);
    // Standing still: GPS wanders, the map does not.
    kept = c.shown;
    for (var i = 0; i < 100; i++) { c.update(Runner.x + (i % 25), Runner.y - (i % 17), false, null); }
    return c.shown == kept;
}

(:test) function routeDirectionTurnsAtTheCorner(l as Logger) as Boolean {
    var n = new Nav(T.route([0, 0, 0, 200, 200, 200], null, false));
    n.update(0.0, 0.0);
    Test.assert(T.near(n.direction() as Float, 0, 0.01));
    n.update(0.0, 100.0);
    Test.assert(T.near(n.direction() as Float, 0, 0.01));
    n.update(0.0, 199.0);
    Test.assert(T.near(n.direction() as Float, 0.785, 0.2));
    n.update(20.0, 200.0);
    Test.assert(T.near(n.direction() as Float, 1.571, 0.01));
    n = new Nav(T.route([0, 0, 0, 200, 0, 0], null, false));      // the turning point
    n.update(0.0, 100.0);
    n.update(0.0, 199.0);
    n.update(0.0, 200.0);
    var d = n.direction();                                       // 7 m each way is the same place
    return d == null || T.near(Math.sin(d), 0, 0.01);
}

(:test) function paceIsReadable(l as Logger) as Boolean {
    l.debug(Ui.pace(3.0));
    return "5:35".equals(Ui.minutes(3.0, 1000.0)) && "5:00".equals(Ui.minutes(3.34, 1000.0))
        && "8:55".equals(Ui.minutes(3.0, 1609.344)) && "--:--".equals(Ui.minutes(0.1, 1000.0));
}

//! Leaves the route on purpose, comes back and follows it again.
(:test) function ownWayIsRecordedAndSaved(l as Logger) as Boolean {
    Application.Storage.clearValues();
    var h = T.header(9, 0);
    h["pts"] = T.b64(T.raw([0, 0, 0, 1000]));
    Receiver.handle(h);
    Receiver.handle({ "t" => "end", "id" => 9 });
    var f = new PathField();
    f.onTimerStart();
    f.tapped(195, 370);                                // close the route chooser
    var m = 1.0d / 111194.93d;
    for (var i = 0; i <= 100; i++) { f.moved(i * 3 * m, 0.0d, true); }
    var n = f.nav as Nav;
    Test.assert(n.state == Nav.ON && T.near(n.along, 300, 3));
    f.saveOwnPath();
    Test.assertEqual(Store.index().size(), 1);         // the route was simply followed: nothing to save
    f.tapped(195, 40);                                 // menu
    f.tapped(195, 40);                                 // Change route
    Test.assert(f.free);
    for (var i = 1; i <= 60; i++) { f.moved(300 * m, i * 3 * m, true); }
    Test.assert(n.state == Nav.ON);                    // 180 m away, and no off-route alarm
    f.tapped(195, 40);
    f.tapped(195, 40);                                 // Follow route
    Test.assert(!f.free && n.state == Nav.OFF);
    f.moved(300 * m, 180 * m, true);
    Test.assert(T.near(n.dist, 180, 3));
    for (var i = 60; i >= 0; i--) { f.moved(500 * m, i * 3 * m, true); }
    Test.assert(n.state == Nav.ON && T.near(n.along, 500, 5));
    f.onTimerStop();
    Test.assertEqual(Store.index().size(), 2);
    var own = Store.index()[0] as Array;
    l.debug("saved " + own[Store.E_LEN] + " m");
    Test.assert(own[Store.E_OWN] && T.near(own[Store.E_LEN] as Number, 300 + 180 + 200 + 180, 25));
    f.tapped(195, 40);
    f.tapped(195, 200);                                // Other route: the chooser
    f.tapped(195, 370);
    f.onTimerReset();
    return Store.selected() == 9 && !f.free && !f.rec.started();
}

//! A saved route whose points cannot be read yet opens as soon as they can.
(:test) function unreadableRouteIsTriedAgain(l as Logger) as Boolean {
    Application.Storage.clearValues();
    var rec = new Recorder();
    rec.add(52.36d, 4.87d);
    for (var i = 1; i <= 100; i++) { rec.addXY(i * 3.0, 0.0); }
    var id = rec.save("Mine");
    var raw = Store.bytes("p" + id) as ByteArray;
    Application.Storage.deleteValue("p" + id);
    Store.select(id);
    var f = new PathField();
    f.compute(new Activity.Info());
    Test.assert(f.route == null);
    Application.Storage.setValue("p" + id, raw);
    f.compute(new Activity.Info());
    Test.assert(f.route != null && (f.route as Route).id == id);
    return true;
}

(:test) function tapsZoomInAndOut(l as Logger) as Boolean {
    Application.Storage.clearValues();
    var f = new PathField();
    f.onTimerStart();
    f.tapped(195, 370);                                // close the route chooser
    Test.assertEqual(f.zoom, f.START_ZOOM);
    f.tapped(300, 200);
    Test.assertEqual(f.zoom, f.START_ZOOM - 1);
    for (var i = 0; i < 9; i++) { f.tapped(300, 200); }
    Test.assertEqual(f.zoom, 0);
    for (var i = 0; i < 9; i++) { f.tapped(90, 200); }
    return f.zoom == f.RADII.size() - 1;
}

//! The largest route the protocol allows must load, start and be searched
//! without hitting the watchdog.
(:test) function largestRouteIsHandled(l as Logger) as Boolean {
    var xy = new Array<Number>[2000];
    for (var i = 0; i < 1000; i++) { xy[2 * i] = i * 30 - 15000; xy[2 * i + 1] = (i % 2) * 20; }
    var r = T.route(xy, null, false);
    var n = new Nav(r);
    for (var i = 0; i < 10; i++) { n.update(14000.0, 10.0); }
    l.debug("free " + System.getSystemStats().freeMemory);
    return n.state == Nav.ON && n.along > 34000;
}
