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
    private Button link;
    private ImageButton send;
    private TextView state;
    private EditText draft;
    private ScrollView scroll;
    private LinearLayout history;
    private int pending;
    private TextView receipt;
    private Sharing sharing;
    private boolean typedMessage;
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

    private final ChatBook book = new ChatBook();
    private LinearLayout composer, chatsBar;
    private TextView title, avatar;
    private ImageButton back;
    private ChatBook.Message pendingMessage;
    private ChatBook.Room pendingRoom;

    private ImageButton icon(int resource, String description) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(resource);
        b.setContentDescription(description);
        b.setTooltipText(description);
        b.setBackgroundResource(android.R.drawable.list_selector_background);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        return b;
    }

    private TextView initials(String name) {
        TextView t = label(name,18,GREEN);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0,0,0,0);
        t.setBackground(theme.panel(0xff103940,0x6600ff88,30));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(42),dp(42)));
        return t;
    }

    private TextView line(String value, int size, int color) {
        TextView t = label(value,size,color);
        t.setTypeface(Typeface.DEFAULT);
        t.setPadding(dp(10),0,dp(6),0);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        theme = new VoyagerTheme(getResources().getDisplayMetrics().density);
        FrameLayout screen = new FrameLayout(this);
        screen.setBackground(theme.grid());
        screen.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        screen.addView(root);
        LinearLayout header = new LinearLayout(this);
        header.setBackgroundColor(NAVY);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(6),dp(8),dp(10),dp(8));
        back = icon(R.drawable.ic_back,"Back to chats");
        back.setOnClickListener(v -> show(null));
        header.addView(back);
        avatar = initials("V");
        header.addView(avatar);
        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        title = line("",19,GREEN);
        title.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        title.setShadowLayer(dp(6),0,0,0x6600ff88);
        identity.addView(title);
        state = line("LoRa offline",13,CYAN);
        state.setMaxLines(2);
        identity.addView(state);
        header.addView(identity,new LinearLayout.LayoutParams(0,-2,1));
        link = button("Connect");
        link.setTextSize(12);
        header.addView(link);
        root.addView(header);

        chatsBar = new LinearLayout(this);
        chatsBar.setGravity(Gravity.CENTER_VERTICAL);
        chatsBar.setPadding(dp(6),0,dp(6),0);
        TextView heading = line("Chats",23,WHITE);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        chatsBar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton add = icon(R.drawable.ic_add,"Join group");
        chatsBar.addView(add);
        root.addView(chatsBar);
        TextView progress = label("",13,CYAN);
        progress.setMaxLines(2);
        progress.setEllipsize(android.text.TextUtils.TruncateAt.END);
        progress.setVisibility(View.GONE);
        root.addView(progress);
        sharing = new Sharing(this,progress);
        add.setOnClickListener(v -> sharing.group());
        progress.setOnClickListener(v -> { if (inChat()) sharing.menu(); });

        scroll = new ScrollView(this);
        history = new LinearLayout(this);
        history.setOrientation(LinearLayout.VERTICAL);
        history.setPadding(dp(10),dp(6),dp(10),dp(10));
        scroll.addView(history);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        composer = new LinearLayout(this);
        composer.setPadding(dp(8),dp(6),dp(8),dp(8));
        composer.setGravity(Gravity.BOTTOM);
        LinearLayout field = new LinearLayout(this);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setBackground(theme.panel(0xff132442,0x5500ccff,24));
        draft = new EditText(this);
        draft.setHint("Message");
        draft.setTypeface(Typeface.DEFAULT);
        draft.setTextSize(16);
        draft.setHintTextColor(0xff99b3c8);
        draft.setBackground(null);
        draft.setMinHeight(dp(48));
        draft.setPadding(dp(16),dp(8),0,dp(8));
        draft.setSingleLine(true);
        draft.setTextColor(WHITE);
        draft.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        draft.setOnEditorActionListener((v, action, event) -> { transmit(); return true; });
        field.addView(draft,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton clip = icon(R.drawable.ic_clip,"Attachments and SOS");
        clip.setOnClickListener(v -> sharing.menu());
        field.addView(clip);
        ImageButton photo = icon(R.drawable.ic_photo,"Send compressed photo");
        photo.setOnClickListener(v -> sharing.photo());
        field.addView(photo);
        LinearLayout.LayoutParams fieldSize = new LinearLayout.LayoutParams(0,-2,1);
        fieldSize.setMarginEnd(dp(6));
        composer.addView(field,fieldSize);
        send = icon(R.drawable.ic_mic,"Record voice note");
        send.setBackground(theme.panel(GREEN,GREEN,24));
        send.setEnabled(false);
        send.setAlpha(0.45f);
        composer.addView(send);
        root.addView(composer);
        setContentView(screen);
        link.setOnClickListener(v -> {
            if (socket == null) choose();
            else disconnect("Disconnected");
        });
        draft.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                boolean empty = s.length()==0;
                send.setImageResource(empty ? R.drawable.ic_mic : R.drawable.ic_send);
                String action = empty ? "Record voice note" : "Send message";
                send.setContentDescription(action);
                send.setTooltipText(action);
            }
            public void afterTextChanged(android.text.Editable s) {}
        });
        send.setOnClickListener(v -> {
            if (draft.length()==0) sharing.voice.record();
            else transmit();
        });
        for (String name : getPreferences(0).getStringSet("rooms",Collections.emptySet())) book.join(name);
        book.join(getPreferences(0).getString("group",""));
        show(null);
    }

    boolean connected() { return socket != null && (send.isEnabled() || pending != 0); }
    boolean inChat() { return book.open != null; }
    String channel() { return inChat() ? book.open.title() : "Chats"; }
    void join(String name) {
        ChatBook.Room room = book.join(name);
        saveRooms();
        show(room);
    }

    private void saveRooms() {
        getPreferences(0).edit().remove("group").putStringSet("rooms",new HashSet<>(book.rooms.keySet())).apply();
    }

    @Override public void onBackPressed() {
        if (inChat()) show(null);
        else super.onBackPressed();
    }

    private String time(ChatBook.Message m) {
        return android.text.format.DateFormat.getTimeFormat(this).format(new Date(m.time));
    }

    private void show(ChatBook.Room room) {
        sharing.voice.stopPlayback();
        if (inChat()) book.open.draft = draft.getText().toString();
        book.select(room);
        history.removeAllViews();
        receipt = null;
        int visibility = inChat() ? View.VISIBLE : View.GONE;
        back.setVisibility(visibility);
        composer.setVisibility(visibility);
        chatsBar.setVisibility(inChat() ? View.GONE : View.VISIBLE);
        title.setText(inChat() ? channel() : "VOYAGER");
        avatar.setText(inChat() ? initial(room) : "V");
        draft.setText(inChat() ? room.draft : "");
        draft.setSelection(draft.length());
        if (inChat()) {
            for (ChatBook.Message m : room.messages) bubble(m);
            if (room.messages.isEmpty()) hint("Public LoRa chat. Nearby radios can read messages.");
            bottom();
        } else {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(draft.getWindowToken(),0);
            listChats();
            scroll.scrollTo(0,0);
        }
    }

    private String initial(ChatBook.Room room) {
        return room.name.isEmpty() ? "G" : room.name.substring(0,1).toUpperCase(Locale.ROOT);
    }

    private void listChats() {
        history.removeAllViews();
        for (ChatBook.Room room : book.recent()) {
            ChatBook.Message last = room.last();
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8),dp(13),dp(8),dp(13));
            row.setBackground(theme.panel(0xee0a132d,0x3300ccff,14));
            row.addView(initials(initial(room)));
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView name = line(room.title(),17,WHITE);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            info.addView(name);
            String preview = last == null ? "Tap to start chatting" : last.sender + ": " + last.text;
            info.addView(line(room.draft.isEmpty() ? preview : "Draft: " + room.draft,14,
                    room.draft.isEmpty() ? 0xffaec4d9 : AMBER));
            row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            LinearLayout meta = new LinearLayout(this);
            meta.setGravity(Gravity.END);
            meta.setOrientation(LinearLayout.VERTICAL);
            if (last != null) meta.addView(line(time(last),12,room.unread>0 ? GREEN : CYAN));
            if (room.unread>0) {
                TextView count = label(String.valueOf(room.unread),12,NAVY);
                count.setPadding(dp(7),dp(2),dp(7),dp(2));
                count.setBackground(theme.panel(GREEN,GREEN,14));
                meta.addView(count);
            }
            row.addView(meta);
            row.setOnClickListener(v -> show(room));
            if (!room.name.isEmpty()) row.setOnLongClickListener(v -> {
                if (pendingRoom == room) {
                    note("Wait for the pending message before leaving.");
                    return true;
                }
                new AlertDialog.Builder(this).setTitle("Leave " + room.title() + "?")
                    .setMessage("This clears the local conversation and its draft.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton("Leave",(dialog,i) -> {
                        book.rooms.remove(room.name);
                        saveRooms();
                        listChats();
                    }).show();
                return true;
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
            p.bottomMargin = dp(5);
            history.addView(row,p);
        }
        if (book.rooms.size()==1) hint("Tap + to join a group.");
        if (!connected()) hint("Pair Voyager_XXXX in Bluetooth settings, then tap Connect.");
    }

    private void hint(String text) {
        TextView t = label(text,13,0xffb9d1e4);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT);
        history.addView(t);
    }

    private void bottom() {
        scroll.post(() -> { if (inChat()) scroll.fullScroll(View.FOCUS_DOWN); });
    }

    private void bubble(ChatBook.Message m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = theme.panel(
            m.mine ? 0xff10433f : 0xff192944,0,15);
        float l = dp(15), s = dp(3);
        bg.setCornerRadii(m.mine ? new float[]{l,l,s,s,l,l,l,l} : new float[]{s,s,l,l,l,l,l,l});
        box.setBackground(bg);
        box.setPadding(dp(12),dp(7),dp(12),dp(6));
        if (!m.mine) {
            TextView who = line(m.sender,13,CYAN);
            who.setPadding(0,0,0,dp(3));
            who.setTypeface(Typeface.DEFAULT_BOLD);
            box.addView(who);
        }
        TextView body = label(m.text,16,WHITE);
        body.setTypeface(Typeface.DEFAULT);
        body.setPadding(0,0,0,dp(2));
        body.setTextIsSelectable(true);
        box.addView(body);
        if (m.audioUri != null) {
            TextView play = line("Play audio",15,GREEN);
            play.setGravity(Gravity.CENTER_VERTICAL);
            play.setMinHeight(dp(48));
            play.setOnClickListener(v -> sharing.voice.play(android.net.Uri.parse(m.audioUri),play));
            box.addView(play);
        }
        if (m.text.matches("geo:-?[0-9]{1,2}\\.[0-9]{6},-?[0-9]{1,3}\\.[0-9]{6}")) {
            TextView map = line("Open map",15,GREEN);
            map.setOnClickListener(v -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(m.text))); }
                catch (android.content.ActivityNotFoundException e) { note("No map app installed."); }
            });
            box.addView(map);
        }
        TextView meta = label(time(m) + "  " + m.status,11,0xffb6ddd8);
        meta.setPadding(0,0,0,0);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(-2,-2);
        right.gravity = Gravity.END;
        box.addView(meta,right);
        if (m == pendingMessage) receipt = meta;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2,-2);
        p.gravity = m.mine ? Gravity.END : Gravity.START;
        p.setMargins(m.mine ? dp(46) : 0,dp(5),m.mine ? 0 : dp(46),0);
        history.addView(box,p);
        if (history.getChildCount()>150) history.removeViewAt(0);
    }

    // File offers are not group-addressed. Keep received clips in General.
    void audioReceived(String name, android.net.Uri uri) {
        ChatBook.Room general = book.rooms.get("");
        ChatBook.Message message = book.add(general,"LoRa audio",name,false);
        message.audioUri = uri.toString();
        if (general == book.open) {
            bubble(message);
            bottom();
        } else {
            if (!inChat()) listChats();
            note("Audio saved. Play it in General.");
        }
    }

    private void updateStatus(String status) {
        pendingMessage.status = status;
        if (receipt != null) receipt.setText(time(pendingMessage) + "  " + status);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code,result,data);
        if (result == RESULT_OK && data != null && data.getData() != null)
            sharing.result(code,data.getData());
    }

    void note(String text) {
        Toast.makeText(this,text,Toast.LENGTH_LONG).show();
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
        if (code == VoiceNotes.PERMISSION) {
            if (results.length > 0 && results[0]==0 && hasWindowFocus()) sharing.voice.record();
            else if (results.length > 0 && results[0]==0) note("Microphone enabled. Tap the mic to record.");
            else note("Microphone permission denied. You can still send audio files.");
            return;
        }
        if (code == 2) {
            if (checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION")==0) sharing.location();
            else note("Location permission denied.");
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
                    link.setText("Disconnect");
                    send.setEnabled(true);
                    send.setAlpha(1f);
                    if (!inChat()) listChats();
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
        if (!inChat() || !send.isEnabled()) {
            note("Message not sent. Connect and wait for any pending message.");
            return;
        }
        if (text.isEmpty()) return;
        int id = new Random().nextInt(Integer.MAX_VALUE) + 1;
        byte[] frame = ("{\"id\":" + id + ",\"text\":" + JSONObject.quote(text)
            + ",\"group\":" + JSONObject.quote(book.open.name) + ",\"sos\":" + sos + "}\n").getBytes(UTF_8);
        typedMessage = typed;
        if (frame.length > 481) { note("Shorten your message."); return; }
        pending = id;
        send.setEnabled(false);
        send.setAlpha(0.45f);
        pendingRoom = book.open;
        pendingMessage = book.add(pendingRoom,"You",sos ? "SOS (all nodes)" : text,true);
        if (typed) draft.setText("");
        bubble(pendingMessage);
        bottom();
        write(frame);
        send.postDelayed(() -> {
            if (pending == id) finishSend("Delivery unknown",false);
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

    private void finishSend(String status, boolean ok) {
        if (pending == 0) return;
        updateStatus(status);
        if (!ok && typedMessage) {
            if (book.open == pendingRoom) {
                if (draft.length()==0) {
                    draft.setText(pendingMessage.text);
                    draft.setSelection(draft.length());
                }
            } else if (pendingRoom.draft.isEmpty()) pendingRoom.draft = pendingMessage.text;
        }
        pending = 0;
        pendingRoom = null;
        pendingMessage = null;
        receipt = null;
        send.setEnabled(socket != null);
        send.setAlpha(socket == null ? 0.45f : 1f);
        if (!inChat()) listChats();
    }

    private void receive(String frame) {
        try {
            JSONObject event = new JSONObject(frame);
            if (event.has("error")) { finishSend(event.getString("error"),false); return; }
            if ("lora_rx".equals(event.optString("response_type"))) {
                JSONObject outer = new JSONObject(event.getString("lora_msg"));
                if (outer.has("file")) { sharing.receive(outer.getString("file")); return; }
                JSONObject inner = new JSONObject(outer.getString("data"));
                String type = inner.getString("pack_type");
                boolean sos = "action".equals(type) && "sos".equals(inner.optString("data"));
                ChatBook.Room room = book.rooms.get(sos ? "" : inner.optString("group"));
                if (room == null || (!sos && !"msg".equals(type))) return;
                String sender = outer.optString("name","Peer");
                ChatBook.Message message = book.add(room,sender,sos ? "SOS" : inner.getString("data"),false);
                if (book.open == room) {
                    boolean atBottom = !scroll.canScrollVertically(1);
                    bubble(message);
                    if (atBottom) bottom();
                } else if (!inChat()) listChats();
                else if (!sos) note("New message in " + room.title());
                if (sos) sharing.voice.background();
                if (sos) new AlertDialog.Builder(this).setTitle("SOS")
                    .setMessage("Radio alert from " + sender).setPositiveButton("OK",null).show();
            } else if (pending != 0 && event.optInt("id") == pending) {
                if ("tx_started".equals(event.optString("response_type"))) updateStatus("On air");
                if ("tx_result".equals(event.optString("response_type"))) {
                    boolean ok = event.getInt("akn") == 1;
                    if (event.optBoolean("noack")) {
                        finishSend(ok ? "\u2713 Broadcast" : "Broadcast failed",ok);
                        return;
                    }
                    finishSend(ok ? "\u2713\u2713 Radio ACK" : "No acknowledgment",ok);
                }
            }
        } catch (JSONException ignored) { /* Ignore unrelated radio payloads. */ }
    }

    private void disconnect(String reason) {
        sharing.disconnected();
        BluetoothSocket old = socket;
        socket = null;
        if (old != null) try { old.close(); } catch (IOException ignored) {}
        finishSend("Delivery unknown",false);
        send.setAlpha(0.45f);
        if (!inChat()) listChats();
        send.setEnabled(false);
        link.setText("Connect");
        state.setText(reason);
    }

    @Override protected void onStop() {
        sharing.voice.background();
        super.onStop();
    }

    @Override protected void onDestroy() {
        disconnect("Closed");
        sharing.stop();
        writer.shutdownNow();
        super.onDestroy();
    }
}
