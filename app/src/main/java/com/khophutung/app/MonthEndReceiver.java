package com.khophutung.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 17:00 ngày cuối tháng: nhắc những khách còn nợ cần thanh toán */
public class MonthEndReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String t = c.getSharedPreferences(Notifier.PREF, Context.MODE_PRIVATE).getString("monthEnd", "");
        if (t != null && !t.isEmpty()) Notifier.show(c, 900, "Cuối tháng: khách cần thanh toán", t);
        Notifier.scheduleMonthEnd(c, t);
    }
}
