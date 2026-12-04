package app.gosai;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import org.json.JSONObject;

public class Widget extends AppWidgetProvider {
    static final String PW = "app.gosai.PW", UP = "app.gosai.UP", DN = "app.gosai.DN",
            MD = "app.gosai.MD", FN = "app.gosai.FN";

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { work(c, null); }

    @Override public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        String a = i.getAction();
        if (a != null && a.startsWith("app.gosai.")) work(c, a);
    }

    private void work(Context c, String action) {
        PendingResult pr = goAsync();
        Ac ac = new Ac(c);
        new Thread(() -> {
            JSONObject st = ac.last();
            String err = null;
            try {
                if (!ac.paired()) throw new Exception("Eşleşmedi");
                if (action != null) {
                    if (!st.has("Pow")) st = ac.status();
                    JSONObject p = change(st, action);
                    render(c, merge(st, p), null); // anında geri bildirim
                    ac.set(p);
                }
                st = ac.status();
            } catch (Exception e) { err = e.getMessage(); }
            render(c, st, err);
            pr.finish();
        }).start();
    }

    static JSONObject change(JSONObject st, String a) throws Exception {
        JSONObject p = new JSONObject();
        int t = st.optInt("SetTem", 24);
        switch (a) {
            case PW: p.put("Pow", 1 - st.optInt("Pow")); break;
            case UP: p.put("SetTem", Math.min(30, t + 1)); break;
            case DN: p.put("SetTem", Math.max(16, t - 1)); break;
            case MD: p.put("Mod", (st.optInt("Mod") + 1) % 5); break;
            case FN: p.put("WdSpd", (st.optInt("WdSpd") + 1) % 6); break;
        }
        return p;
    }

    static JSONObject merge(JSONObject st, JSONObject p) throws Exception {
        JSONObject r = new JSONObject(st.toString());
        for (java.util.Iterator<String> k = p.keys(); k.hasNext(); ) { String n = k.next(); r.put(n, p.get(n)); }
        return r;
    }

    static void render(Context c, JSONObject st, String err) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        boolean on = st.optInt("Pow") == 1;
        int mod = Math.max(0, Math.min(4, st.optInt("Mod"))), color = MainActivity.MODE_COLOR[mod];
        v.setTextViewText(R.id.w_name, new Ac(c).name());
        v.setTextViewText(R.id.w_temp, st.has("SetTem") ? st.optInt("SetTem") + "°" : "--");
        String info = err != null ? "⚠ " + err
                : (on ? Ac.MODES[mod] : "Kapalı") + " · Fan " + Ac.FANS[Math.max(0, Math.min(5, st.optInt("WdSpd")))]
                  + (st.has("room") ? " · Oda " + st.optInt("room") + "°" : "");
        v.setTextViewText(R.id.w_info, info);
        v.setInt(R.id.w_power_bg, "setColorFilter", on ? color : 0x33FFFFFF);
        v.setImageViewResource(R.id.w_mode, MainActivity.MODE_ICON[mod]);
        v.setInt(R.id.w_mode, "setColorFilter", on ? color : 0xFFFFFFFF);
        click(c, v, R.id.w_power, PW);
        click(c, v, R.id.w_up, UP);
        click(c, v, R.id.w_down, DN);
        click(c, v, R.id.w_mode, MD);
        click(c, v, R.id.w_fan, FN);
        v.setOnClickPendingIntent(R.id.w_open, PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c, Widget.class), v);
    }

    private static void click(Context c, RemoteViews v, int id, String a) {
        v.setOnClickPendingIntent(id, PendingIntent.getBroadcast(c, a.hashCode(),
                new Intent(c, Widget.class).setAction(a), PendingIntent.FLAG_IMMUTABLE));
    }
}
