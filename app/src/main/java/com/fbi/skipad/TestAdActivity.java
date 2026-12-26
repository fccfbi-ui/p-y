package com.fbi.skipad;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 内置模拟开屏广告页：右上角「跳过 5」倒计时按钮。
 * 服务开启后应被自动点掉；下方「跳过登录」是假按钮，不应被误点。
 */
public class TestAdActivity extends Activity {

    private Button skipBtn;
    private int remain = 5;
    private boolean done = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (done) return;
            remain--;
            if (remain <= 0) {
                done = true;
                Toast.makeText(TestAdActivity.this,
                        "倒计时结束还没被自动跳过：检查无障碍服务是否开启、总开关是否打开",
                        Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            skipBtn.setText("跳过 " + remain);
            handler.postDelayed(this, 1000L);
        }
    };

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#7B1FA2"), Color.parseColor("#311B92")});
        root.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("模拟开屏广告");
        title.setTextSize(34);
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        tp.gravity = Gravity.CENTER;
        tp.bottomMargin = dp(80);
        root.addView(title, tp);

        TextView desc = new TextView(this);
        desc.setText("这是一张假的广告画面\n服务开启时，右上角「跳过」会被自动点掉\n你不用动手，等它自己消失");
        desc.setTextSize(16);
        desc.setTextColor(Color.WHITE);
        desc.setGravity(Gravity.CENTER);
        desc.setLineSpacing(0, 1.4f);
        FrameLayout.LayoutParams dpLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        dpLp.gravity = Gravity.CENTER;
        dpLp.topMargin = dp(90);
        root.addView(desc, dpLp);

        skipBtn = new Button(this);
        skipBtn.setText("跳过 " + remain);
        skipBtn.setTextSize(15);
        skipBtn.setTextColor(Color.WHITE);
        skipBtn.setAllCaps(false);
        skipBtn.setContentDescription("跳过");
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Color.parseColor("#66000000"));
        pill.setCornerRadius(dp(20));
        skipBtn.setBackground(pill);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(110), dp(42));
        sp.gravity = Gravity.TOP | Gravity.END;
        sp.topMargin = dp(48);
        sp.rightMargin = dp(16);
        skipBtn.setLayoutParams(sp);
        skipBtn.setOnClickListener(v -> {
            if (done) return;
            done = true;
            Toast.makeText(this, "已跳过测试广告，自动跳过生效", Toast.LENGTH_SHORT).show();
            finish();
        });
        root.addView(skipBtn);

        // 假按钮：验证不会误点「跳过登录」
        Button decoy = new Button(this);
        decoy.setText("跳过登录");
        decoy.setTextSize(15);
        decoy.setTextColor(Color.parseColor("#16181D"));
        decoy.setAllCaps(false);
        GradientDrawable decoyBg = new GradientDrawable();
        decoyBg.setColor(Color.WHITE);
        decoyBg.setCornerRadius(dp(10));
        decoy.setBackground(decoyBg);
        FrameLayout.LayoutParams decoyLp = new FrameLayout.LayoutParams(dp(160), dp(48));
        decoyLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        decoyLp.bottomMargin = dp(90);
        decoy.setLayoutParams(decoyLp);
        decoy.setOnClickListener(v -> Toast.makeText(this,
                "点到了「跳过登录」假按钮（手动点的才算，自动不该点它）", Toast.LENGTH_LONG).show());
        root.addView(decoy);

        TextView hint = new TextView(this);
        hint.setText("下方「跳过登录」是防误点测试，自动跳过不应该点它");
        hint.setTextSize(13);
        hint.setTextColor(Color.WHITE);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hp.gravity = Gravity.BOTTOM;
        hp.bottomMargin = dp(48);
        root.addView(hint, hp);

        setContentView(root);
        handler.postDelayed(ticker, 1000L);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        // 测试结束立即收回放行，避免之后误点自身界面
        Prefs.sp(this).edit().putLong(Prefs.K_TEST_UNTIL, 0L).apply();
        super.onDestroy();
    }
}
