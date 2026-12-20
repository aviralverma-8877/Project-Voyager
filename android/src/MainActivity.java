package org.voyager.radio;

import android.app.*;
import android.bluetooth.*;
import android.content.Intent;
import android.graphics.Typeface;
import static org.voyager.radio.VoyagerTheme.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public class MainActivity extends Activity {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final String CONNECT = "android.permission.BLUETOOTH_CONNECT";
    private VoyagerTheme theme;
    private BluetoothSocket socket;
    private Button link, send;
    private TextView state, help;
    private EditText draft;
    private ScrollView scroll;
    private LinearLayout history;
    private int pending;
    private TextView receipt;
    private Sharing sharing;
    String group = "";
    private Button share;
    private boolean clearDraft;
    private final java.util.concurrent.ExecutorService writer =
        java.util.concurrent.Executors.newSingleThreadExecutor();

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView label(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(dp(8), dp(7), dp(8), dp(7));
        return t;
    }

    private Button button(String title) {
        Button b = new Button(this);
        b.setText(title);
        theme.button(b,true);
        return b;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        theme = new VoyagerTheme(getResources().getDisplayMetrics().density);
        FrameLayout screen = new FrameLayout(this);
        screen.setBackground(theme.grid());
        screen.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12),dp(10),dp(12),dp(10));
        screen.addView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackground(theme.header());
        header.setPadding(dp(16),dp(8),dp(16),dp(10));
        TextView title = label("PROJECT VOYAGER",26,GREEN);
        title.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(0.10f);
        title.setShadowLayer(dp(10),0,0,0x9900ff88);
        title.setMaxLines(1);
        title.setAutoSizeTextTypeUniformWithConfiguration(12,26,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        header.addView(title,new LinearLayout.LayoutParams(-1,dp(48)));
        state = label("Offline  /  LoRa chat",14,CYAN);
        state.setPadding(0,0,0,dp(4));
        state.setGravity(Gravity.CENTER);
        state.setMaxLines(2);
        state.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(state);
        root.addView(header);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            // Keep the conversation visible above the keyboard on short screens.
            title.setVisibility(b-t < dp(420) ? View.GONE : View.VISIBLE);
            header.setVisibility(b-t < dp(270) ? View.GONE : View.VISIBLE);
        });
        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(0,dp(10),0,dp(4));
        link = button("Connect");
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(link);
        share = new Button(this);
        theme.button(share,false);
        share.setMaxLines(2);
        share.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams shareSize = new LinearLayout.LayoutParams(0,-2,1);
        shareSize.setMarginStart(dp(8));
        actions.addView(share,shareSize);
        root.addView(actions);
        TextView progress = label("",13,CYAN);
        progress.setSingleLine(true);
        progress.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        progress.setVisibility(View.GONE);
        root.addView(progress);
        sharing = new Sharing(this,progress);
        join(getPreferences(0).getString("group",""));
        share.setOnClickListener(v -> sharing.menu());

        scroll = new ScrollView(this);
        history = new LinearLayout(this);
        history.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(history);
        root.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout composer = new LinearLayout(this);
        draft = new EditText(this);
        composer.setPadding(0,dp(8),0,0);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        draft.setHint("Short message");
        draft.setTypeface(Typeface.MONOSPACE);
        draft.setTextSize(16);
        draft.setHintTextColor(0xff99b3c8);
        draft.setBackground(theme.panel(NAVY,0xaa00ccff,9));
        draft.setMinHeight(dp(48));
        draft.setPadding(dp(12),dp(6),dp(12),dp(6));
        draft.setSingleLine(true);
        draft.setTextColor(WHITE);
        draft.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        draft.setOnEditorActionListener((v, action, event) -> { transmit(); return true; });
        LinearLayout.LayoutParams draftSize = new LinearLayout.LayoutParams(0,-2,1);
        draftSize.setMarginEnd(dp(8));
        composer.addView(draft,draftSize);
        send = button("Send");
        send.setEnabled(false);
        composer.addView(send);
        root.addView(composer);
        setContentView(screen);
        help = label("Pair Voyager_XXXX in Android Bluetooth settings, then tap Connect.",14,AMBER);
        help.setPadding(dp(14),dp(12),dp(14),dp(12));
        help.setBackground(theme.panel(0xf02b2530,AMBER,10));
        help.setLineSpacing(dp(3),1);
        LinearLayout.LayoutParams helpSize = new LinearLayout.LayoutParams(-1,-2);
        helpSize.topMargin = dp(8);
        history.addView(help,helpSize);
        link.setOnClickListener(v -> {
            if (socket == null) choose();
            else disconnect("Disconnected");
        });
        send.setOnClickListener(v -> transmit());
    }

    boolean connected() { return socket != null && (send.isEnabled() || pending != 0); }
    String channel() { return group.isEmpty() ? "General" : "#" + group; }
    void join(String name) {
        group = name;
        share.setText("Share & SOS\n" + channel());
        share.setContentDescription(channel() + ", share, groups and SOS");
        getPreferences(0).edit().putString("group",group).apply();
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code,result,data);
        if (result == RESULT_OK && data != null && data.getData() != null)
            sharing.result(code,data.getData());
    }

    TextView note(String text, boolean mine) {
        TextView t = label(text, 16, WHITE);
        t.setBackground(theme.panel(mine ? 0xf20b3035 : 0xf20a1933,
            mine ? 0x9900ff88 : 0x9900ccff,10));
        t.setPadding(dp(12),dp(9),dp(12),dp(9));
        t.setLineSpacing(dp(2),1);
        t.setTextIsSelectable(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2,-2);
        p.gravity = mine ? Gravity.END : Gravity.START;
        p.setMargins(mine ? dp(30) : 0, dp(6), mine ? 0 : dp(30), dp(6));
        history.addView(t,p);
        if (history.getChildCount() > 150) history.removeViewAt(0);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        return t;
    }

    private void choose() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(CONNECT) != 0) {
            requestPermissions(new String[]{CONNECT}, 1);
            return;
        }
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        if (adapter == null) { state.setText("Bluetooth unavailable"); return; }
        if (!adapter.isEnabled()) { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return; }
        ArrayList<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
        String[] names = new String[devices.size()];
        for (int i=0; i<names.length; ++i) {
            BluetoothDevice d = devices.get(i);
            names[i] = d.getName() + "\n" + d.getAddress();
        }
        new AlertDialog.Builder(this).setTitle("Choose paired Voyager")
            .setItems(names, (dialog,i) -> connect(devices.get(i)))
            .setPositiveButton("Bluetooth settings", (dialog,i) ->
                startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))
            .setNegativeButton("Cancel", null).show();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code == 2) {
            if (checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION")==0) sharing.location();
            else note("Location permission denied.",false);
            return;
        }
        if (results.length > 0 && results[0] == 0) choose();
        else state.setText("Allow Nearby devices to connect.");
    }

    private void connect(BluetoothDevice device) {
        final BluetoothSocket s;
        final String name = device.getName();
        try { s = device.createRfcommSocketToServiceRecord(SPP); }
        catch (IOException e) { state.setText("Bluetooth unavailable"); return; }
        socket = s;
        state.setText("Connecting to " + name);
        link.setText("Cancel");
        new Thread(() -> {
            try {
                s.connect();
                runOnUiThread(() -> {
                    if (socket != s) return;
                    state.setText("Connected  /  " + name);
                    history.removeView(help);
                    link.setText("Disconnect");
                    send.setEnabled(true);
                });
                Reader in = new BufferedReader(new InputStreamReader(s.getInputStream(), UTF_8));
                StringBuilder buf = new StringBuilder();
                for (int c; (c = in.read()) != -1;) {
                    if (c == '\n') {
                        String frame = buf.toString();
                        buf.setLength(0);
                        runOnUiThread(() -> { if (socket == s) receive(frame); });
                    } else if (buf.length() < 2048) buf.append((char)c);
                    else throw new IOException("Oversized frame");
                }
            } catch (IOException | SecurityException ignored) {
                // Closing the socket also interrupts a pending connect/read.
            } finally {
                runOnUiThread(() -> { if (socket == s) disconnect("Link closed. Check pairing and reconnect."); });
            }
        }).start();
    }

    private void transmit() {
        transmit(draft.getText().toString().trim(),false,true);
    }

    void transmit(String text, boolean sos) { transmit(text,sos,false); }
    private void transmit(String text, boolean sos, boolean typed) {
        if (!send.isEnabled()) {
            note("Message not sent. Connect and wait for any pending message.",false);
            return;
        }
        if (text.isEmpty()) return;
        int id = new Random().nextInt(Integer.MAX_VALUE) + 1;
        byte[] frame = ("{\"id\":" + id + ",\"text\":" + JSONObject.quote(text)
            + ",\"group\":" + JSONObject.quote(group) + ",\"sos\":" + sos + "}\n").getBytes(UTF_8);
        clearDraft = typed;
        if (frame.length > 481) { note("Shorten your message.", false); return; }
        draft.setEnabled(false);
        pending = id;
        send.setEnabled(false);
        note((sos ? "All nodes" : channel()) + "\n" + text, true);
        receipt = note("Queued", true);
        write(frame);
        send.postDelayed(() -> {
            if (pending == id) finishSend("Timed out. Delivery unknown.");
        }, 180000);
    }

    void fileFrame(String payload) {
        write(("{\"file\":" + JSONObject.quote(payload) + "}\n").getBytes(UTF_8));
    }

    private void write(byte[] frame) {
        BluetoothSocket s = socket;
        if (s == null) return;
        writer.execute(() -> {
            try { s.getOutputStream().write(frame); }
            catch (IOException e) {
                runOnUiThread(() -> { if (socket == s) disconnect("Write failed"); });
            }
        });
    }

    private void finishSend(String status) {
        if (pending == 0) return;
        receipt.setText(status);
        draft.setEnabled(true);
        pending = 0;
        send.setEnabled(socket != null);
    }

    private void receive(String frame) {
        try {
            JSONObject event = new JSONObject(frame);
            if (event.has("error")) { finishSend(event.getString("error")); return; }
            if ("lora_rx".equals(event.optString("response_type"))) {
                JSONObject outer = new JSONObject(event.getString("lora_msg"));
                if (outer.has("file")) { sharing.receive(outer.getString("file")); return; }
                JSONObject inner = new JSONObject(outer.getString("data"));
                String type = inner.getString("pack_type");
                boolean sos = "action".equals(type) && "sos".equals(inner.optString("data"));
                if (sos || ("msg".equals(type) && group.equals(inner.optString("group")))) {
                    String text = inner.getString("data");
                    TextView row = note(outer.optString("name","Peer") + " / " +
                        (sos ? "SOS" : channel()) + "\n" + text,false);
                    if (text.matches("geo:-?[0-9]{1,2}\\.[0-9]{6},-?[0-9]{1,3}\\.[0-9]{6}")) {
                        row.append("\nOpen map");
                        row.setOnClickListener(v -> {
                            try { startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(text))); }
                            catch (android.content.ActivityNotFoundException e) { note("No map app installed.",false); }
                        });
                    }
                }
            } else if (pending != 0 && event.optInt("id") == pending) {
                if ("tx_started".equals(event.optString("response_type"))) receipt.setText("On air");
                if ("tx_result".equals(event.optString("response_type"))) {
                    boolean ok = event.getInt("akn") == 1;
                    if (ok && clearDraft) draft.setText("");
                    if (event.optBoolean("noack")) {
                        finishSend(ok ? "Broadcast sent" : "Broadcast failed");
                        return;
                    }
                    finishSend(ok ? "Peer acknowledged" : "No acknowledgment");
                }
            }
        } catch (JSONException ignored) { /* Ignore unrelated radio payloads. */ }
    }

    private void disconnect(String reason) {
        sharing.disconnected();
        BluetoothSocket old = socket;
        socket = null;
        if (old != null) try { old.close(); } catch (IOException ignored) {}
        finishSend("Delivery unknown");
        send.setEnabled(false);
        link.setText("Connect");
        state.setText(reason);
    }

    @Override protected void onDestroy() {
        disconnect("Closed");
        sharing.stop();
        writer.shutdownNow();
        super.onDestroy();
    }
}
