package com.s23hype.navbar;
import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.View;

public final class MainActivity extends Activity {
    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(28),dp(28),dp(28),dp(28));
        TextView title = new TextView(this);
        title.setText("NavBar");
        title.setTextColor(Color.WHITE);
        title.setTextSize(34);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView sub = new TextView(this);
        sub.setText("Phase 1 · Experimental\n\nEnable NavBar in LSPosed, select System UI only, then reboot.\n\nRequires modern Xposed API 102 and Android 15+.\nApp opening and closing remain stock.\n\nIf you experience issues, disable the module and reboot.");
        sub.setGravity(Gravity.CENTER);
        sub.setTextSize(15);
        sub.setTextColor(0xffbdbdbd);
        root.addView(sub);
        View pill = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.WHITE);
        shape.setCornerRadius(dp(3));
        pill.setBackground(shape);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(142), dp(5));
        pp.topMargin = dp(28);
        root.addView(pill, pp);
        TextView credit = new TextView(this);
        credit.setText("s23_hype");
        credit.setTextColor(0xff888888);
        credit.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1,-2);
        cp.topMargin = dp(22);
        root.addView(credit,cp);
        setContentView(root);
    }
}
