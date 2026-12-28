import Toybox.Application;
import Toybox.Lang;
import Toybox.StringUtil;

//! Handles one protocol message (docs/PROTOCOL.md) and returns the reply.
//! A route becomes visible only when "end" confirms that every part arrived,
//! so an interrupted transfer can never leave a half route on the watch.
(:background)
module Receiver {
    const PROTOCOL = 1;
    const MAX_POINTS = 1000;
    const MAX_MAPS = 12;
    const MAX_PART = 6000;

    function handle(msg) as Dictionary {
        if (!(msg instanceof Dictionary)) { return fail(null, "format"); }
        var t = msg["t"];
        var id = msg["id"];
        try {
            if ("list".equals(t)) { return list(); }
            if (!(id instanceof Number) || id <= 0) { return fail(t, "id"); }
            if ("route".equals(t)) { return route(id, msg); }
            if ("map".equals(t)) { return map(id, msg); }
            if ("end".equals(t)) { return end(id, msg); }
            if ("sel".equals(t)) {
                if (Store.find(id) == null) { return fail(t, "unknown"); }
                Store.select(id);
                return ok(t, id);
            }
            if ("del".equals(t)) {
                Store.remove(id);
                return ok(t, id);
            }
        } catch (e) {
            // Storage full, bad base64, or a value of the wrong type.
            return fail(t, "store");
        }
        return fail(t, "type");
    }

    function route(id as Number, msg as Dictionary) as Dictionary {
        if (msg["v"] != PROTOCOL) { return fail("route", "version"); }
        var name = msg["name"];
        var pts = decode(msg["pts"]);
        var turns = decode(msg["turns"]);
        var maps = msg["maps"];
        if (!(name instanceof String) || !(msg["len"] instanceof Number)
            || !(msg["lat"] instanceof Number) || !(msg["lon"] instanceof Number)
            || !(maps instanceof Number) || maps < 0 || maps > MAX_MAPS
            || pts == null || pts.size() < 8 || pts.size() % 4 != 0
            || pts.size() > MAX_POINTS * 4
            || (turns != null && turns.size() % 3 != 0)) {
            return fail("route", "format");
        }
        if (name.length() > 24) { name = name.substring(0, 24); }
        // New data goes under a temporary id until "end".
        Application.Storage.setValue("np", pts);
        Application.Storage.setValue("nt", turns != null ? turns : []b);
        Application.Storage.setValue("tmp",
            [id, name, msg["len"], msg["lat"], msg["lon"], maps, false] as Application.PropertyValueType);
        Application.Storage.setValue("got", 0);
        return ok("route", id);
    }

    function map(id as Number, msg as Dictionary) as Dictionary {
        var tmp = Application.Storage.getValue("tmp");
        var i = msg["i"];
        if (!(tmp instanceof Array) || tmp[Store.E_ID] != id) { return fail("map", "order"); }
        if (!(i instanceof Number) || i < 0 || i >= (tmp[Store.E_MAPS] as Number)) {
            return fail("map", "format");
        }
        var data = decode(msg["d"]);
        if (data == null || data.size() == 0 || data.size() > MAX_PART) { return fail("map", "format"); }
        Application.Storage.setValue("n" + i, data);
        var got = Application.Storage.getValue("got") as Number;
        Application.Storage.setValue("got", got | (1 << i));
        var r = ok("map", id);
        r["i"] = i;
        return r;
    }

    function end(id as Number, msg as Dictionary) as Dictionary {
        var tmp = Application.Storage.getValue("tmp");
        if (!(tmp instanceof Array) || tmp[Store.E_ID] != id) { return fail("end", "order"); }
        var maps = tmp[Store.E_MAPS] as Number;
        if (Application.Storage.getValue("got") != (1 << maps) - 1) { return fail("end", "missing"); }
        move("np", "p" + id);
        move("nt", "t" + id);
        for (var i = 0; i < maps; i++) { move("n" + i, "m" + id + "_" + i); }
        Application.Storage.deleteValue("tmp");
        Application.Storage.deleteValue("got");
        Store.publish(tmp);
        if (msg["sel"] != false) { Store.select(id); }
        return ok("end", id);
    }

    function move(from as String, to as String) as Void {
        Application.Storage.setValue(to, Application.Storage.getValue(from));
        Application.Storage.deleteValue(from);
    }

    function list() as Dictionary {
        var idx = Store.index();
        var out = [] as Array;
        for (var i = 0; i < idx.size(); i++) {
            var e = idx[i] as Array;
            out.add([e[Store.E_ID], e[Store.E_NAME], e[Store.E_LEN], e[Store.E_OWN]]);
        }
        return { "t" => "list", "ok" => true, "v" => PROTOCOL, "sel" => Store.selected(), "routes" => out };
    }

    function decode(s) as ByteArray? {
        if (!(s instanceof String) || s.length() == 0) { return null; }
        return StringUtil.convertEncodedString(s, {
            :fromRepresentation => StringUtil.REPRESENTATION_STRING_BASE64,
            :toRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY
        }) as ByteArray;
    }

    function ok(t, id) as Dictionary {
        return { "t" => t, "id" => id, "ok" => true };
    }

    function fail(t, why as String) as Dictionary {
        return { "t" => t, "ok" => false, "err" => why };
    }
}
