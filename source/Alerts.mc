import Toybox.Attention;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

//! Vibration that can be told apart without looking:
//! left = one long pulse, right = two short pulses, off route = three.
module Alerts {
    function buzz(pulses as Array<Number>) as Void {
        if (!Store.flag("vibe", true) || !(Attention has :vibrate)) { return; }
        var p = [] as Array<Attention.VibeProfile>;
        for (var i = 0; i < pulses.size(); i++) {
            if (i > 0) { p.add(new Attention.VibeProfile(0, 150)); }
            p.add(new Attention.VibeProfile(100, pulses[i]));
        }
        Attention.vibrate(p);
    }

    function turn(type as Number) as Void { buzz(type < 0 ? [700] : [200, 200]); }
    function offRoute() as Void { buzz([400, 400, 400]); }
    function good() as Void { buzz([150]); }
    function finish() as Void { buzz([200, 200, 800]); }
}

//! Full-screen notice shown over other Run screens. Garmin shows these only
//! after they are enabled in Run settings > Alerts > Connect IQ.
class NoticeView extends WatchUi.DataFieldAlert {
    private var _type as Number;
    private var _text as String;
    private var _color as Number;

    function initialize(type as Number, text as String, color as Number) {
        DataFieldAlert.initialize();
        _type = type;
        _text = text;
        _color = color;
    }

    function onUpdate(dc as Dc) as Void {
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();
        var w = dc.getWidth();
        var h = dc.getHeight();
        dc.setAntiAlias(true);
        Ui.color(dc, _color);
        if (_type != 99) { Ui.turnIcon(dc, w / 2, h * 2 / 5, h / 7, _type); }
        Ui.color(dc, Ui.WHITE);
        Ui.fit(dc, w / 2, _type == 99 ? h / 2 : h * 7 / 10, Graphics.FONT_MEDIUM, _text, w * 8 / 10);
    }
}
