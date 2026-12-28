import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;

//! World to screen transform for one frame.
class Camera {
    var x as Float;          // world position shown at (sx, sy)
    var y as Float;
    var scale as Float;      // pixels per metre
    var sx as Number;
    var sy as Number;
    var c as Float;
    var s as Float;
    var midX as Float = 0.0; // world position of the visible circle
    var midY as Float = 0.0;
    var radius as Float = 0.0;

    function initialize(wx as Float, wy as Float, pxPerM as Float, heading as Float,
                        screenX as Number, screenY as Number, w as Number, h as Number) {
        x = wx; y = wy; scale = pxPerM; sx = screenX; sy = screenY;
        c = (Math.cos(heading) * scale).toFloat();
        s = (Math.sin(heading) * scale).toFloat();
        var r = (w / 2 - sx) / (scale * scale);
        var u = (sy - h / 2) / (scale * scale);
        midX = x + r * c + u * s;
        midY = y - r * s + u * c;
        radius = (w > h ? w : h) / 2 / scale;
    }

    function atX(wx as Numeric, wy as Numeric) as Float { return (sx + (wx - x) * c - (wy - y) * s).toFloat(); }
    function atY(wx as Numeric, wy as Numeric) as Float { return (sy - (wx - x) * s - (wy - y) * c).toFloat(); }
}

//! Vector street map, stored as compact 250 m cells (docs/PROTOCOL.md).
//! Only cells inside the round screen are read and drawn.
class MapLayer {
    const CELL = 250;
    // Work per frame: points, plus the fixed cost of each shape. The watchdog stops
    // an app that does too much at once; 3000 still worked in the simulator.
    const BUDGET = 2500;
    // The farther out, the simpler the map (metres shown around the runner):
    const FAR = 250;         // from here no buildings and small paths
    const COARSE = 500;      // from here only main roads, water and green areas
    // path, street, main road, water, rail, building, green, lake
    private const COLORS = [0x7FA070, 0x8C8C8C, 0xC8B070, 0x3A7CC8, 0x9A6A9A, 0x453D38, 0x173A1F, 0x143763] as Array<Number>;
    private const WIDTHS = [2, 3, 5, 4, 2] as Array<Number>;
    private var _data as Array<ByteArray> = [] as Array<ByteArray>;
    private var _cells as Dictionary<Number, Number> = {} as Dictionary<Number, Number>;
    private var _lines as Dictionary<Number, Number> = {} as Dictionary<Number, Number>;   // where the lines of a cell start

    function load(id as Number, count as Number) as Void {
        for (var k = 0; k < count; k++) {
            var b = Store.bytes("m" + id + "_" + k);
            if (b != null) { addChunk(b); }
        }
    }

    function addChunk(b as ByteArray) as Void {
        var chunk = _data.size();
        _data.add(b);
        var o = 0;
        while (o + 6 <= b.size()) {
            var len = (b[o + 4] << 8) | b[o + 5];
            if (o + 6 + len > b.size()) { break; }
            var key = (b[o] << 24) | (b[o + 1] << 16) | (b[o + 2] << 8) | b[o + 3];
            _cells[key] = (chunk << 16) | o;
            var end = o + 6 + len;
            o += 6;
            while (o < end && (b[o] & 0xFF) >= 0xA0) { o += 1 + 2 * (b[o] & 31); }
            _lines[key] = o;
            o = end;
        }
    }

    function cellCount() as Number { return _cells.size(); }

    //! Draws the cells in view, nearest first; returns the work done.
    //! Areas are drawn first so that streets are on top, but only with the budget
    //! that the route and the streets leave. In a very dense view paths go too.
    function draw(dc as Dc, cam as Camera, simple as Boolean, routePoints as Number) as Number {
        if (_cells.size() == 0) { return 0; }
        var cx = Math.floor(cam.midX / CELL).toNumber();
        var cy = Math.floor(cam.midY / CELL).toNumber();
        var rings = Math.ceil(cam.radius / CELL).toNumber();
        if (rings > 4) { rings = 4; }
        var reach = cam.radius + CELL * 0.71;
        reach = reach * reach;
        var refs = [] as Array<Number>;
        var at = [] as Array<Number>;
        for (var r = 0; r <= rings; r++) {
            for (var i = -r; i <= r; i++) {
                var step = (i == -r || i == r) ? 1 : 2 * r;
                for (var j = -r; j <= r; j += step) {
                    var dx = (cx + i + 0.5) * CELL - cam.midX;
                    var dy = (cy + j + 0.5) * CELL - cam.midY;
                    if (dx * dx + dy * dy > reach) { continue; }
                    var key = Geo.pack(cx + i, cy + j);
                    var ref = _cells[key];
                    if (ref != null) {
                        refs.add(ref);
                        at.add(key);
                    }
                }
            }
        }
        // Smooth edges would leave a thin line where two cells meet.
        dc.setAntiAlias(false);
        var far = cam.radius > FAR;
        var coarse = cam.radius > COARSE;
        var need = 0;
        for (var k = 0; k < refs.size(); k++) {
            var o = refs[k] & 0xFFFF;
            var b = _data[refs[k] >> 16];
            need += o + 6 + ((b[o + 4] << 8) | b[o + 5]) - (_lines[at[k]] as Number);
        }
        need = coarse ? need / 4 : need * 7 / 10;     // bytes to work
        var total = BUDGET - routePoints;
        var paths = !far && need <= total;
        var budget = total - need;
        if (!paths && budget < 400) { budget = 400; }
        var areas = 0;
        for (var k = 0; k < refs.size() && areas < budget; k++) {
            areas += drawAreas(dc, cam, refs[k], at[k], simple, budget - areas);
        }
        dc.setAntiAlias(true);
        var lines = 0;
        for (var k = 0; k < refs.size() && areas + lines < total; k++) {
            lines += drawLines(dc, cam, refs[k], at[k], _lines[at[k]] as Number, coarse, paths);
        }
        return areas + lines;
    }

    //! Filled shapes are stored before the lines of a cell.
    private function drawAreas(dc as Dc, cam as Camera, ref as Number, at as Number,
                               simple as Boolean, left as Number) as Number {
        var b = _data[ref >> 16];
        var o = ref & 0xFFFF;
        var end = _lines[at] as Number;
        o += 6;
        var ox = cam.atX(Geo.px(at) * CELL, Geo.py(at) * CELL);
        var oy = cam.atY(Geo.px(at) * CELL, Geo.py(at) * CELL);
        var c = cam.c;
        var s = cam.s;
        var plain = simple || cam.radius > FAR;
        var last = -1;
        var used = 0;
        while (o < end && used < left) {
            var kind = b[o] >> 5;
            var n = b[o] & 31;
            if (kind == 5 && plain) { break; }     // buildings are the last areas
            o++;
            if (kind == 6 && simple) { o += 2 * n; continue; }
            var pts = new Array<Graphics.Point2D>[n];
            for (var k = 0; k < n; k++) {
                var x = b[o];
                var y = b[o + 1];
                pts[k] = [ox + x * c - y * s, oy - x * s - y * c] as Graphics.Point2D;
                o += 2;
            }
            if (kind != last) {
                last = kind;
                dc.setColor(COLORS[kind], Graphics.COLOR_TRANSPARENT);
            }
            dc.fillPolygon(pts);
            used += n + 2;
        }
        return used;
    }

    private function drawLines(dc as Dc, cam as Camera, ref as Number, at as Number,
                               from as Number, coarse as Boolean, paths as Boolean) as Number {
        var b = _data[ref >> 16];
        var o = ref & 0xFFFF;
        var end = o + 6 + ((b[o + 4] << 8) | b[o + 5]);
        o = from;
        var ox = cam.atX(Geo.px(at) * CELL, Geo.py(at) * CELL);
        var oy = cam.atY(Geo.px(at) * CELL, Geo.py(at) * CELL);
        var c = cam.c;
        var s = cam.s;
        var wide = cam.radius < 100 ? 2 : 1;
        var thin = cam.radius > FAR ? 1 : 0;
        var last = -1;
        var used = 0;
        while (o < end) {
            var kind = b[o] >> 5;
            var n = b[o] & 31;
            o++;
            if ((kind == 0 && !paths) || (coarse && kind != 2 && kind != 3)) { o += 2 * n; continue; }
            if (kind != last) {
                last = kind;
                dc.setPenWidth(coarse ? 2 : WIDTHS[kind] * wide - thin);
                dc.setColor(COLORS[kind], Graphics.COLOR_TRANSPARENT);
            }
            var x = b[o];
            var y = b[o + 1];
            var ax = ox + x * c - y * s;
            var ay = oy - x * s - y * c;
            for (var k = 1; k < n; k++) {
                o += 2;
                x = b[o];
                y = b[o + 1];
                var bx = ox + x * c - y * s;
                var by = oy - x * s - y * c;
                dc.drawLine(ax, ay, bx, by);
                ax = bx;
                ay = by;
            }
            o += 2;
            used += n + 2;
        }
        return used;
    }
}
