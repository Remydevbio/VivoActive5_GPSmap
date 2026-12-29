import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.System;

//! Shared colours, icons and text formatting. Black pixels are switched off on
//! AMOLED, so everything is drawn as thin bright shapes on black.
module Ui {
    const ROUTE = 0xFFB000;
    const PASSED = 0x7A5400;
    const WHITE = 0xFFFFFF;
    const DIM = 0xA8A8A8;
    const ALERT = 0xFF3B30;
    const GOOD = 0x4CD964;

    function distance(m as Float) as String {
        if (m < 0) { m = 0.0; }
        if (System.getDeviceSettings().distanceUnits == System.UNIT_STATUTE) {
            var mi = m / 1609.344;
            if (mi < 0.19) { return (Math.round(m * 3.28084 / 20) * 20).format("%d") + " ft"; }
            return mi.format("%.2f") + " mi";
        }
        if (m < 995) {
            var step = m < 100 ? 5 : 10;
            return (Math.round(m / step) * step).format("%d") + " m";
        }
        return (m / 1000).format(m < 9950 ? "%.2f" : "%.1f") + " km";
    }

    //! Minutes per kilometre or mile, in steps of 5 seconds like Garmin's own pace.
    function pace(speed as Float) as String {
        var mile = System.getDeviceSettings().paceUnits == System.UNIT_STATUTE;
        return mile ? minutes(speed, 1609.344) + " /mi" : minutes(speed, 1000.0) + " /km";
    }

    function minutes(speed as Float, metres as Float) as String {
        if (speed < 0.5) { return "--:--"; }
        var s = (Math.round(metres / speed / 5) * 5).toNumber();
        return (s / 60) + ":" + (s % 60).format("%02d");
    }

    function color(dc as Dc, c as Number) as Void { dc.setColor(c, Graphics.COLOR_TRANSPARENT); }

    //! Arrow pointing "a" radians clockwise from up.
    function pointer(dc as Dc, x as Numeric, y as Numeric, size as Numeric, a as Float) as Void {
        var c = Math.cos(a);
        var s = Math.sin(a);
        dc.fillPolygon([
            pt(x, y, 0, -size, c, s), pt(x, y, size * 0.75, size * 0.8, c, s),
            pt(x, y, 0, size * 0.4, c, s), pt(x, y, -size * 0.75, size * 0.8, c, s)
        ] as Array<Graphics.Point2D>);
    }

    //! Small filled triangle marking the direction of travel.
    function chevron(dc as Dc, x as Numeric, y as Numeric, size as Numeric, a as Float) as Void {
        var c = Math.cos(a);
        var s = Math.sin(a);
        dc.fillPolygon([
            pt(x, y, 0, -size, c, s), pt(x, y, size * 0.8, size * 0.7, c, s),
            pt(x, y, -size * 0.8, size * 0.7, c, s)
        ] as Array<Graphics.Point2D>);
    }

    function pt(x as Numeric, y as Numeric, px as Numeric, py as Numeric, c as Decimal, s as Decimal) as Graphics.Point2D {
        return [x + px * c - py * s, y + px * s + py * c] as Graphics.Point2D;
    }

    //! Turn symbol: a stem, a bend and an arrow head, centred on (x, y).
    function turnIcon(dc as Dc, x as Number, y as Number, r as Number, type as Number) as Void {
        var side = type < 0 ? -1 : 1;
        var a = type.abs();
        dc.setPenWidth(r / 4 + 1);
        if (a == Turn.UTURN) {
            var g = r / 2;
            dc.drawLine(x + side * -g, y + r, x + side * -g, y - g);
            dc.drawArc(x, y - g, g, Graphics.ARC_COUNTER_CLOCKWISE, 0, 180);
            dc.drawLine(x + side * g, y - g, x + side * g, y + r / 4);
            chevron(dc, x + side * g, y + r / 2, r * 0.5, Math.PI.toFloat());
            return;
        }
        var ang = side * (a == Turn.NONE ? 0.0 : (a == Turn.SLIGHT ? 0.8 : (a == Turn.NORMAL ? 1.571 : 2.4)));
        var bx = x - side * (a == Turn.NONE ? 0 : r / 3);
        var arm = a == Turn.NONE ? r * 0.4 : r * 0.8;
        var ex = bx + Math.sin(ang) * arm;
        var ey = y - Math.cos(ang) * arm;
        dc.drawLine(bx, y + r, bx, y);
        dc.fillCircle(bx, y, r / 8);
        dc.drawLine(bx, y, ex, ey);
        chevron(dc, ex, ey, r * 0.5, ang.toFloat());
    }

    //! Text that fits: smaller letters first, then shortened.
    function fit(dc as Dc, x as Number, y as Number, font as Graphics.FontDefinition, text as String, width as Number) as Void {
        var t = text;
        var f = dc.getTextWidthInPixels(t, font) > width ? Graphics.FONT_XTINY : font;
        while (t.length() > 3 && dc.getTextWidthInPixels(t, f) > width) {
            t = t.substring(0, t.length() - 3) + "..";
        }
        dc.drawText(x, y, f, t, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
