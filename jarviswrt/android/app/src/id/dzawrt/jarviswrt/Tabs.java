package id.dzawrt.jarviswrt;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Tab bawah: Remote | Web UI | Terminal | File | Setting.
 *  Ikon vektor + label satu baris (v1.1 label patah "Remot e" karena
 *  emoji + teks panjang di tombol sempit). Tidak menimpa konten. */
public final class Tabs {
    public static final int REMOTE = 0, WEBUI = 1, TERMINAL = 2, FILE = 3, SETTINGS = 4;
    private static final String[] LABELS = {"Remote", "Web UI", "Terminal", "File", "Setting"};
    private static final int[] ICONS = {Icons.REMOTE, Icons.GLOBE, Icons.TERMINAL,
            Icons.FOLDER, Icons.GEAR};
    private static final int[] COLORS = {Ui.BLUE, Ui.PURPLE, Ui.TEAL, Ui.PINK, Ui.ORANGE};

    private Tabs() {}

    public static LinearLayout bar(Activity act, int current) {
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF0F1B36);
        bar.setPadding(Ui.dp(act, 4), Ui.dp(act, 5), Ui.dp(act, 4), Ui.dp(act, 6));
        for (int i = 0; i < LABELS.length; i++) {
            final int tab = i;
            boolean active = i == current;
            LinearLayout cell = new LinearLayout(act);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(Ui.rounded(active ? COLORS[i] : 0xFF16213F, 14, act));
            cell.setPadding(Ui.dp(act, 2), Ui.dp(act, 6), Ui.dp(act, 2), Ui.dp(act, 6));
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setContentDescription("Tab " + LABELS[i]);

            ImageView icon = new ImageView(act);
            icon.setImageDrawable(Icons.drawable(ICONS[i],
                    active ? Color.WHITE : Ui.MUTED, Ui.dp(act, 22)));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    Ui.dp(act, 22), Ui.dp(act, 22));
            icon.setLayoutParams(ilp);
            cell.addView(icon);

            TextView label = Ui.text(act, LABELS[i], 11f,
                    active ? Color.WHITE : Ui.MUTED, true);
            label.setSingleLine(true);
            label.setMaxLines(1);
            label.setGravity(Gravity.CENTER);
            label.setIncludeFontPadding(false);
            label.setPadding(0, Ui.dp(act, 3), 0, 0);
            cell.addView(label);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(act, 54), 1f);
            lp.setMargins(Ui.dp(act, 2), 0, Ui.dp(act, 2), 0);
            cell.setLayoutParams(lp);
            cell.setOnClickListener(v -> {
                // Umpan balik seketika: tab yang ditekan menyala dulu.
                v.setAlpha(0.65f);
                v.animate().alpha(1f).setDuration(180).start();
                if (tab != current) go(act, tab);
            });
            bar.addView(cell);
        }
        return bar;
    }

    private static void go(Activity act, int tab) {
        Class<?> target;
        switch (tab) {
            case WEBUI: target = WebUiActivity.class; break;
            case TERMINAL: target = TerminalActivity.class; break;
            case FILE: target = FileManagerActivity.class; break;
            case SETTINGS: target = SettingsActivity.class; break;
            default: target = MainActivity.class;
        }
        if (tab == TERMINAL && act instanceof MainActivity) {
            ((MainActivity) act).openTerminalTab();
            return;
        }
        Intent intent = new Intent(act, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        act.startActivity(intent);
    }
}
