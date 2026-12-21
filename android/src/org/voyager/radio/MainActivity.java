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
    private ImageButton send, clip, photo;
    private TextView state;
    private EditText draft;
    private ScrollView scroll;
    private LinearLayout history;
    private int pending;
    private TextView receipt;
    private Sharing sharing;
    LiveShare live;
    private boolean carPending;
    private PairDialog pairing;
    private static final int CAMERA_PERMISSION = 4;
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
        title.setOnClickListener(v -> { if (isPrivate()) renameDialog(book.open); });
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
        ImageButton add = icon(R.drawable.ic_add,"New chat");
        chatsBar.addView(add);
        root.addView(chatsBar);
        TextView progress = label("",13,CYAN);
        progress.setMaxLines(2);
        progress.setEllipsize(android.text.TextUtils.TruncateAt.END);
        progress.setVisibility(View.GONE);
        root.addView(progress);
        TextView liveBanner = label("",14,GREEN);
        liveBanner.setVisibility(View.GONE);
        liveBanner.setPadding(dp(14),dp(10),dp(14),dp(10));
        root.addView(liveBanner);
        live = new LiveShare(this,liveBanner);
        sharing = new Sharing(this,progress);
        pairing = new PairDialog(this);
        add.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("New chat")
            .setItems(new String[]{"Start private chat","Scan private QR","Join group"},(d,i) -> {
                if (i == 2) sharing.group();
                else startPairing(i == 0);
            }).show());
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
        clip = icon(R.drawable.ic_clip,"Attachments and SOS");
        clip.setOnClickListener(v -> sharing.menu());
        field.addView(clip);
        photo = icon(R.drawable.ic_photo,"Send compressed photo");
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
        for (String code : getPreferences(0).getStringSet("invites",Collections.emptySet())) {
            try {
                ChatBook.Room room = book.joinPrivate(PrivateChat.fromInvite(code));
                if (room.mergeTitle(getPreferences(0).getString("title." + room.name,"")))
                    room.pendingTitle = getPreferences(0).getBoolean("pending." + room.name,false);
            }
            catch (IllegalArgumentException invalid) { note("Invalid saved private chat key."); }
        }
        show(null);
    }

    boolean connected() { return socket != null && (send.isEnabled() || pending != 0); }
    ChatBook.Room currentRoom() { return book.open; }
    boolean inChat() { return book.open != null; }
    String channel() { return inChat() ? book.open.title() : "Chats"; }
    void join(String name) {
        ChatBook.Room room = book.join(name);
        saveRooms();
        show(room);
    }

    private void saveRooms() {
        Set<String> groups = new HashSet<>(), invites = new HashSet<>();
        for (ChatBook.Room room : book.rooms.values()) {
            if (room.secret == null) groups.add(room.name);
            else invites.add(room.secret.invite());
        }
        getPreferences(0).edit().remove("group").putStringSet("rooms",groups)
                .putStringSet("invites",invites).apply();
    }

    ChatBook.Room privateRoom() { return isPrivate() ? book.open : null; }
    ChatBook.Room room(String group) { return book.rooms.get(group); }
    boolean isPrivate() { return inChat() && book.open.secret != null; }

    void openPrivate(PrivateChat chat) {
        ChatBook.Room room = book.joinPrivate(chat);
        saveRooms();
        show(room);
    }

    private void confirmLeave(ChatBook.Room room) {
        if (pendingRoom == room || sharing.busyIn(room)) {
            note("Finish the message or transfer before leaving.");
            return;
        }
        new AlertDialog.Builder(this).setTitle("Leave " + room.title() + "?")
            .setMessage("This clears the conversation, its draft and any private chat key on this phone.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Leave",(dialog,i) -> {
                CarMessages.clear(this,room);
                if (live.target==room) live.stop(true);
                sharing.forget(room);
                getPreferences(0).edit().remove("title." + room.name)
                        .remove("pending." + room.name).apply();
                book.rooms.remove(room.name);
                VoyagerCarService.refresh();
                saveRooms();
                listChats();
            }).show();
    }

    private void renameDialog(ChatBook.Room room) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Private " + room.name.substring(1,7));
        input.setText(room.label());
        input.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Rename private chat")
            .setMessage("Both participants will see this name. Leave it blank to restore the default.")
            .setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!room.rename(input.getText().toString().trim())) {
                input.setError("Use up to 32 characters and 96 UTF-8 bytes.");
                return;
            }
            dialog.dismiss();
            updateTitle(room);
            if (room.pendingTitle) {
                note(connected() ? "Name saved. Waiting for peer confirmation." : "Name saved. Will sync when connected.");
                syncTitle(room,3);
            }
        });
    }

    private void updateTitle(ChatBook.Room room) {
        getPreferences(0).edit().putString("title." + room.name,room.titleState())
                .putBoolean("pending." + room.name,room.pendingTitle).apply();
        if (book.open == room) title.setText(room.title());
        else if (!inChat()) listChats();
    }

    private void sendTitle(ChatBook.Room room, String data) {
        try { fileFrame(room.secret.sealTitle(data)); }
        catch (java.security.GeneralSecurityException error) { note("Could not encrypt chat name."); }
    }

    private void syncTitle(ChatBook.Room room, int attempts) {
        if (!connected() || !room.pendingTitle || book.rooms.get(room.name) != room) return;
        String current = room.titleState();
        BluetoothSocket link = socket;
        sendTitle(room,"R" + current);
        title.postDelayed(() -> {
            if (socket != link || !room.pendingTitle || !current.equals(room.titleState())) return;
            if (attempts > 1) syncTitle(room,attempts-1);
            else if (book.open == room) note("Name unconfirmed. Reopen this chat to retry.");
        },6000);
    }

    private void receiveTitle(String frame) {
        if (frame.length() <= 16 || frame.charAt(15) != ':') return;
        ChatBook.Room room = book.rooms.get(frame.substring(2,15));
        if (room == null || room.secret == null) return;
        String before = room.titleState();
        boolean pending = room.pendingTitle;
        String reply = room.receiveTitle(frame);
        if (reply != null) sendTitle(room,reply);
        if (!before.equals(room.titleState()) || pending != room.pendingTitle) {
            updateTitle(room);
            note(before.equals(room.titleState()) ? "Chat name confirmed" : "Peer renamed the chat to " + room.title());
        }
    }

    private void startPairing(boolean host) {
        if (!sharing.canSend()) return;
        if (pending != 0) { note("Wait for your message to finish sending."); return; }
        if (!host && checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA},CAMERA_PERMISSION);
            return;
        }
        pairing.start(host);
    }

    void pairFrame(String group, String payload) {
        int id = new Random().nextInt(Integer.MAX_VALUE) + 1;
        write(("{\"id\":" + id + ",\"group\":" + JSONObject.quote(group)
                + ",\"text\":" + JSONObject.quote(payload) + "}\n").getBytes(UTF_8));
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
        if (room != null) CarMessages.clear(this,room);
        VoyagerCarService.refresh();
        clip.setContentDescription(isPrivate() ? "Encrypted attachments" : "Attachments and SOS");
        photo.setVisibility(isPrivate() ? View.GONE : View.VISIBLE);
        draft.setHint(isPrivate() ? "Encrypted message" : "Message");
        history.removeAllViews();
        receipt = null;
        int visibility = inChat() ? View.VISIBLE : View.GONE;
        back.setVisibility(visibility);
        composer.setVisibility(visibility);
        chatsBar.setVisibility(inChat() ? View.GONE : View.VISIBLE);
        title.setClickable(isPrivate());
        title.setTooltipText(isPrivate() ? "Rename private chat" : null);
        title.setText(inChat() ? channel() : "VOYAGER");
        if (isPrivate() && room.pendingTitle) syncTitle(room,3);
        avatar.setText(inChat() ? initial(room) : "V");
        draft.setText(inChat() ? room.draft : "");
        draft.setSelection(draft.length());
        if (inChat()) {
            for (ChatBook.Message m : room.messages) bubble(m);
            if (isPrivate()) hint("Encrypted chat. Tap the title to rename it.");
            else if (room.messages.isEmpty()) hint("Public LoRa chat. Nearby radios can read messages.");
            bottom();
        } else {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(draft.getWindowToken(),0);
            listChats();
            scroll.scrollTo(0,0);
        }
    }

    private String initial(ChatBook.Room room) {
        if (room.secret != null) return "P";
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
                if (room.secret == null) confirmLeave(room);
                else new AlertDialog.Builder(this).setTitle(room.title())
                        .setItems(new String[]{"Rename chat","Leave chat"},(d,i) -> {
                            if (i == 0) renameDialog(room);
                            else confirmLeave(room);
                        }).show();
                return true;
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
            p.bottomMargin = dp(5);
            history.addView(row,p);
        }
        if (book.rooms.size()==1) hint("Tap + to start a private chat or join a group.");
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
        if (m.attachment != null) {
            TextView save = line("Save a copy",15,GREEN);
            save.setMinHeight(dp(48));
            save.setGravity(Gravity.CENTER_VERTICAL);
            save.setOnClickListener(v -> sharing.exportPrivate(m.attachment,m.text));
            box.addView(save);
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

    void privateAttachment(ChatBook.Room target, File file, String name, boolean audio) {
        boolean mine = file == null;
        ChatBook.Message message = book.add(target,mine ? "You" : "Private peer",name,mine);
        if (mine) message.status = "Peer verified";
        message.attachment = file;
        if (audio) message.audioUri = android.net.Uri.fromFile(file).toString();
        if (target == book.open) {
            bubble(message);
            bottom();
        } else {
            if (!inChat()) listChats();
            if (!mine) note("Attachment received in " + target.title());
        }
    }

    // Public file offers are not group-addressed. Keep received clips in General.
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
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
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
        if (code == 48) {
            if (connected() && live.precise()) CarMessages.enable(this,true);
            else note("Precise location unavailable. You can still enable Android Auto with device GPS.");
            return;
        }
        if (code == LiveShare.PERMISSION) {
            note("Choose Live location again after allowing precise GPS.");
            return;
        }
        if (code == CarMessages.PERMISSIONS) return;
        if (code == Sharing.NOTIFICATIONS) return; // Optional. Transfers work without notification access.
        if (code == CAMERA_PERMISSION) {
            if (results.length > 0 && results[0] == 0) startPairing(false);
            else note("Camera permission is needed to scan. You can still show a QR code.");
            return;
        }
        if (code == VoiceNotes.PERMISSION) {
            if (results.length > 0 && results[0]==0 && hasWindowFocus()) sharing.voice.record();
            else if (results.length > 0 && results[0]==0) note("Microphone enabled. Tap the mic to record.");
            else note("Microphone permission denied. You can still send audio files.");
            return;
        }
        if (code == 2) {
            if (checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION") == android.content.pm.PackageManager.PERMISSION_GRANTED) sharing.location();
            else note("Location permission denied.");
            return;
        }
        if (results.length > 0 && results[0] == 0) choose();
        else state.setText("Allow Nearby devices to connect.");
    }

    private void connect(BluetoothDevice device) {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            note("Allow Nearby devices to connect.");
            return;
        }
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
                    for (ChatBook.Room room : book.rooms.values())
                        if (room.pendingTitle) syncTitle(room,3);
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
        sendTo(book.open,text,sos,typed,false);
    }

    boolean sendTo(ChatBook.Room target, String text, boolean sos, boolean typed, boolean car) {
        if (target == null || room(target.name) != target || !connected() || pending != 0) {
            note("Message not sent. Connect and wait for any pending message.");
            return false;
        }
        if (text.isEmpty()) return false;
        String payload = text;
        if (target.secret != null) {
            if (text.getBytes(UTF_8).length > 63) {
                note("Private messages allow 63 UTF-8 bytes. Shorten your text.");
                return false;
            }
            if ((!typed && !car) || sos) { note("Use the private attachment menu for files and audio."); return false; }
            try { payload = target.secret.seal(text); }
            catch (java.security.GeneralSecurityException e) {
                note("Encryption failed. Message not sent.");
                return false;
            }
        }
        int id = new Random().nextInt(Integer.MAX_VALUE) + 1;
        byte[] frame = ("{\"id\":" + id + ",\"text\":" + JSONObject.quote(payload)
            + ",\"group\":" + JSONObject.quote(target.name) + ",\"sos\":" + sos + "}\n").getBytes(UTF_8);

        if (frame.length > 481) { note("Shorten your message."); return false; }
        typedMessage = typed;
        carPending = car;
        pending = id;
        send.setEnabled(false);
        send.setAlpha(0.45f);
        pendingRoom = target;
        pendingMessage = book.add(pendingRoom,"You",sos ? "SOS (all nodes)" : text,true);
        if (typed) draft.setText("");
        if (book.open == target) { bubble(pendingMessage); bottom(); }
        else if (!inChat()) listChats();
        write(frame);
        send.postDelayed(() -> {
            if (pending == id) finishSend("Delivery unknown",false);
        }, 180000);
        return true;
    }

    void queryGps() { write("{\"gps\":true}\n".getBytes(UTF_8)); }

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
        if (carPending) VoyagerCarService.feedback(status);
        carPending = false;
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
            if (event.has("gps")) {
                live.board(event.optBoolean("gps"),event.optInt("lat",Integer.MAX_VALUE),
                    event.optInt("lon",Integer.MAX_VALUE));
                return;
            }
            if (event.has("error")) { finishSend(event.getString("error"),false); return; }
            if ("lora_rx".equals(event.optString("response_type"))) {
                JSONObject outer = new JSONObject(event.getString("lora_msg"));
                if (outer.has("file")) {
                    String frameData = outer.getString("file");
                    if (frameData.startsWith("L:")) live.receive(frameData);
                    else if (frameData.startsWith("N:")) receiveTitle(frameData);
                    else sharing.receive(frameData);
                    return;
                }
                JSONObject inner = new JSONObject(outer.getString("data"));
                String type = inner.getString("pack_type");
                boolean sos = "action".equals(type) && "sos".equals(inner.optString("data"));
                String group = sos ? "" : inner.optString("group");
                ChatBook.Room room = book.rooms.get(group);
                if (room == null && group.startsWith("!") && "msg".equals(type)) {
                    pairing.receive(group,inner.getString("data"));
                    return;
                }
                if (room == null || (!sos && !"msg".equals(type))) return;
                String sender = outer.optString("name","Peer");
                String text = sos ? "SOS" : inner.getString("data");
                if (room.secret != null) {
                    text = room.secret.open(text);
                    if (text == null) return;
                    sender = "Private peer";
                }
                ChatBook.Message message = book.add(room,sender,text,false);
                CarMessages.incoming(this,room,message);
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

    void toggleCar() {
        if (CarMessages.phone() == this) { CarMessages.disable(this); return; }
        if (!connected()) { note("Connect a Voyager first."); return; }
        new AlertDialog.Builder(this).setTitle("Enable Android Auto?")
            .setMessage("All chats, including private messages, can appear in notifications and be read aloud in the car. Phone GPS is optional. Your location is sent only after you choose Share. Access ends on radio disconnect.")
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Enable + phone GPS",(d,i) -> {
                if (!connected()) return;
                if (!live.precise()) {
                    requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION,
                        android.Manifest.permission.ACCESS_FINE_LOCATION},48);
                } else CarMessages.enable(this,true);
            })
            .setPositiveButton("Enable",(d,i) -> {
                if (connected()) CarMessages.enable(this,false);
            }).show();
    }

    List<ChatBook.Room> carRooms() { return book.recent(); }
    void markRead(ChatBook.Room room) {
        room.unread = 0;
        CarMessages.clear(this,room);
        if (!inChat()) listChats();
        VoyagerCarService.refresh();
    }
    boolean offerVoice(ChatBook.Room room, byte[] clip) {
        return connected() && pending == 0 && room(room.name) == room && sharing.offerVoice(room,clip);
    }

    private void disconnect(String reason) {
        live.disconnect();
        CarMessages.disable(this);
        pairing.disconnect();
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

    @Override protected void onPause() {
        pairing.cancel();
        super.onPause();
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
