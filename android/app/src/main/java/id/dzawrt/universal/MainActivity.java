package id.dzawrt.universal;
import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;
public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        TextView t = new TextView(this);
        t.setText("DzaWrt Universal\nAPK dex universal Muse × Farid");
        t.setTextSize(22); t.setGravity(Gravity.CENTER); t.setPadding(48,48,48,48);
        setContentView(t);
    }
}
