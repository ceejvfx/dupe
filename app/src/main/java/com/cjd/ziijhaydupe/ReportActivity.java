package com.cjd.ziijhaydupe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * "Report a problem" (Settings -> Help): an in-app feedback
 * form that never sends anything by itself. The user writes
 * the report, may attach one screenshot they pick, sees the
 * exact app/device lines that will be added, and then hands
 * the report to their own email or share app to review and
 * send to the developer. With no connection or no email app,
 * the draft stays saved on the phone (offline) and the text
 * can be copied or shared instead. No account, no tracking,
 * no logs, files or location are collected.
 */
public class ReportActivity extends Activity {

    private static final int REQ_SCREENSHOT = 731;
    private static final String PREFS = "report_draft";

    private int typeIndex = 0;
    private TextView[] typeChips;
    private EditText etSummary;
    private EditText etDescription;
    private EditText etSteps;
    private EditText etContact;
    private ImageView ivScreenshot;
    private TextView tvScreenshotNote;
    private Button btnAttach;
    private Button btnRemoveShot;
    private TextView tvStatus;
    private Uri screenshotUri;
    private boolean cleared;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applyAppTheme();
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(color(R.attr.appBg));
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(24), dp(20), dp(32));
        scroll.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView back = text("\u2039  Settings", 15, true,
                color(R.attr.appAccent));
        back.setPadding(0, 0, 0, dp(10));
        back.setOnClickListener(v -> finish());
        col.addView(back);

        col.addView(text("Report a problem", 26, true,
                color(R.attr.appInk)));
        TextView intro = text("Tell the developer what went "
                + "wrong, or send a suggestion. Nothing is sent "
                + "from inside Dupe by CJVFX \u2014 you review the "
                + "finished report in your own email or share "
                + "app and press Send yourself.",
                14, false, color(R.attr.appInkSoft));
        intro.setPadding(0, dp(6), 0, dp(4));
        col.addView(intro);

        // Type picker
        LinearLayout form = card();
        form.addView(label("What kind of report is this?"));
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        typeChips = new TextView[ReportLogic.TYPES.length];
        for (int i = 0; i < ReportLogic.TYPES.length; i++) {
            final int idx = i;
            TextView chip = text(ReportLogic.TYPES[i], 13,
                    false, color(R.attr.appInkSoft));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), dp(9), dp(4), dp(9));
            chip.setOnClickListener(v -> {
                typeIndex = idx;
                paintChips();
            });
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f);
            if (i > 0) lp.leftMargin = dp(6);
            chips.addView(chip, lp);
            typeChips[i] = chip;
        }
        form.addView(chips);

        form.addView(label("Short summary (optional)"));
        etSummary = field("One line, like \u201CHibernate "
                + "button does nothing\u201D", 1);
        form.addView(etSummary);

        form.addView(label("What happened?"));
        etDescription = field("Describe the problem or your "
                + "idea. What did you expect, and what "
                + "happened instead?", 5);
        form.addView(etDescription);

        form.addView(label("Steps to reproduce (optional)"));
        etSteps = field("1. Open ...\n2. Tap ...\n3. ...", 3);
        form.addView(etSteps);

        form.addView(label("Your email for a reply (optional)"));
        etContact = field("Only if you want an answer back", 1);
        etContact.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        form.addView(etContact);
        col.addView(form);

        // Optional screenshot
        LinearLayout shot = card();
        shot.addView(text("Screenshot (optional)", 16, true,
                color(R.attr.appInk)));
        tvScreenshotNote = text("Attach a picture only if it "
                + "helps explain the problem. Check it first "
                + "\u2014 whatever is visible in it is what "
                + "gets sent.", 13, false,
                color(R.attr.appInkSoft));
        tvScreenshotNote.setPadding(0, dp(4), 0, dp(4));
        shot.addView(tvScreenshotNote);
        ivScreenshot = new ImageView(this);
        ivScreenshot.setAdjustViewBounds(true);
        ivScreenshot.setMaxHeight(dp(260));
        ivScreenshot.setVisibility(View.GONE);
        ivScreenshot.setContentDescription(
                "Attached screenshot preview");
        shot.addView(ivScreenshot);
        btnAttach = softButton("Attach a screenshot");
        btnAttach.setOnClickListener(v -> pickScreenshot());
        shot.addView(btnAttach);
        btnRemoveShot = softButton("Remove screenshot");
        btnRemoveShot.setVisibility(View.GONE);
        btnRemoveShot.setOnClickListener(v -> {
            screenshotUri = null;
            paintScreenshot();
            saveDraft(false);
        });
        shot.addView(btnRemoveShot);
        col.addView(shot);

        // Exactly what is added automatically
        LinearLayout info = card();
        info.addView(text("Added automatically", 16, true,
                color(R.attr.appInk)));
        TextView infoBody = text(deviceInfo()
                + "\n\nThese lines help reproduce the problem. "
                + "Nothing else is added \u2014 no location, "
                + "no phone number, no files, no logs, no "
                + "account or device IDs.",
                13, false, color(R.attr.appInkSoft));
        infoBody.setPadding(0, dp(4), 0, 0);
        info.addView(infoBody);
        col.addView(info);

        // Privacy, in plain words
        LinearLayout privacy = card();
        privacy.addView(text("Your privacy", 16, true,
                color(R.attr.appInk)));
        TextView privacyBody = text("This form works fully "
                + "offline. Your draft is saved only on this "
                + "phone until you clear it. Dupe by CJVFX does not "
                + "upload or send the report: tapping \u201CSend "
                + "by email\u201D or \u201CShare report\u201D "
                + "opens another app with the report filled in, "
                + "addressed to " + ReportLogic.SUPPORT_EMAIL
                + " for email, and you can read or change "
                + "everything before sending.",
                13, false, color(R.attr.appInkSoft));
        privacyBody.setPadding(0, dp(4), 0, 0);
        privacy.addView(privacyBody);
        col.addView(privacy);

        Button btnEmail = primaryButton("Send by email");
        btnEmail.setOnClickListener(v -> sendByEmail());
        col.addView(btnEmail);

        Button btnShare = softButton("Share report");
        btnShare.setOnClickListener(v -> shareReport());
        col.addView(btnShare);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button btnDraft = softButton("Save draft");
        btnDraft.setOnClickListener(v -> saveDraft(true));
        Button btnCopy = softButton("Copy report");
        btnCopy.setOnClickListener(v -> copyReport());
        LinearLayout.LayoutParams half =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams half2 =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half2.leftMargin = dp(8);
        row.addView(btnDraft, half);
        row.addView(btnCopy, half2);
        col.addView(row);

        TextView clear = text("Clear draft", 14, true,
                color(R.attr.appError));
        clear.setGravity(Gravity.CENTER);
        clear.setPadding(0, dp(16), 0, dp(4));
        clear.setOnClickListener(v -> clearDraft());
        col.addView(clear);

        tvStatus = text("", 13, false,
                color(R.attr.appInkSoft));
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setPadding(0, dp(6), 0, 0);
        col.addView(tvStatus);

        setContentView(scroll);
        restoreDraft();
        paintChips();
        paintScreenshot();
    }

        /** Same appearance + accent choice as the main screen. */
    private void applyAppTheme() {
        android.content.SharedPreferences prefs =
                getSharedPreferences("dupe", MODE_PRIVATE);
        int mode = prefs.getInt("themeMode", 0);
        boolean dark;
        if (mode == 1) dark = false;
        else if (mode == 2) dark = true;
        else {
            int night = getResources().getConfiguration().uiMode
                    & android.content.res.Configuration
                            .UI_MODE_NIGHT_MASK;
            dark = night == android.content.res.Configuration
                    .UI_MODE_NIGHT_YES;
        }
        setTheme(dark ? R.style.Theme_ZiiJHayDupe_Dark
                : R.style.Theme_ZiiJHayDupe_Light);
        int[] accents = {R.style.AccentBlue,
                R.style.AccentViolet, R.style.AccentGreen,
                R.style.AccentOrange, R.style.AccentPink};
        getTheme().applyStyle(accents[AccentThemes.normalize(
                prefs.getInt("accentTheme", 0))], true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Keep an offline draft so leaving (or losing the
        // connection / email app) never loses the report.
        if (!cleared && hasContent()) saveDraft(false);
    }

    // -----------------------------------------------------
    // Form state

    private boolean hasContent() {
        return !etSummary.getText().toString().trim().isEmpty()
                || !etDescription.getText().toString()
                        .trim().isEmpty()
                || !etSteps.getText().toString().trim().isEmpty()
                || !etContact.getText().toString()
                        .trim().isEmpty()
                || screenshotUri != null;
    }

    private boolean requireDescription() {
        if (ReportLogic.readyToSend(
                etDescription.getText().toString())) {
            return true;
        }
        Toast.makeText(this, "Please describe what happened "
                + "first \u2014 or save a draft and finish it "
                + "later.", Toast.LENGTH_LONG).show();
        etDescription.requestFocus();
        return false;
    }

    private String subject() {
        return ReportLogic.subject("Dupe by CJVFX", versionName(),
                typeIndex, etSummary.getText().toString(),
                etDescription.getText().toString());
    }

    private String reportText() {
        return ReportLogic.body("Dupe by CJVFX", typeIndex,
                etSummary.getText().toString(),
                etDescription.getText().toString(),
                etSteps.getText().toString(),
                etContact.getText().toString(),
                screenshotUri != null, deviceInfo());
    }

    private String versionName() {
        try {
            PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? ""
                    : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** The exact auto-added block, shown on screen first. */
    private String deviceInfo() {
        String version = versionName();
        long code = 0;
        try {
            PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            code = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode()
                    : info.versionCode;
        } catch (Exception ignored) {}
        String model = (Build.MANUFACTURER + " "
                + Build.MODEL).trim();
        return "App: Dupe by CJVFX " + version + " (" + code + ")\n"
                + "Package: " + getPackageName() + "\n"
                + "Android: " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Phone: " + model + " (" + Build.DEVICE
                + ")\n"
                + "Language: "
                + Locale.getDefault().toLanguageTag() + "\n"
                + "Time zone: " + TimeZone.getDefault().getID();
    }

    // -----------------------------------------------------
    // Sending: the user's own apps do the sending

    private Intent reportIntent(boolean email) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        if (screenshotUri != null) {
            String type = null;
            try {
                type = getContentResolver()
                        .getType(screenshotUri);
            } catch (Exception ignored) {}
            intent.setType(type != null ? type : "image/*");
            intent.putExtra(Intent.EXTRA_STREAM,
                    screenshotUri);
            intent.addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newUri(
                    getContentResolver(), "Screenshot",
                    screenshotUri));
        } else {
            intent.setType(email ? "message/rfc822"
                    : "text/plain");
        }
        if (email) {
            intent.putExtra(Intent.EXTRA_EMAIL,
                    new String[]{ReportLogic.SUPPORT_EMAIL});
        }
        intent.putExtra(Intent.EXTRA_SUBJECT, subject());
        intent.putExtra(Intent.EXTRA_TEXT, reportText());
        return intent;
    }

    private void sendByEmail() {
        if (!requireDescription()) return;
        saveDraft(false);
        try {
            startActivity(Intent.createChooser(
                    reportIntent(true), "Send report by email"));
            tvStatus.setText("Your email app has the report "
                    + "\u2014 review it there and press Send. "
                    + "The draft stays here until you clear it.");
        } catch (Exception e) {
            noAppFallback("No email app was found on this "
                    + "phone. Your report is saved as a draft "
                    + "on this phone \u2014 share it another "
                    + "way, or copy it and send it to "
                    + ReportLogic.SUPPORT_EMAIL + " later.");
        }
    }

    private void shareReport() {
        if (!requireDescription()) return;
        saveDraft(false);
        try {
            startActivity(Intent.createChooser(
                    reportIntent(false), "Share report"));
        } catch (Exception e) {
            noAppFallback("No app could share the report. "
                    + "Your draft is saved on this phone "
                    + "\u2014 copy the report instead and paste "
                    + "it anywhere.");
        }
    }

    private void noAppFallback(String message) {
        new AlertDialog.Builder(this)
                .setTitle("Report saved as a draft")
                .setMessage(message)
                .setPositiveButton("Copy report",
                        (d, w) -> copyReport())
                .setNegativeButton("Keep draft", null)
                .show();
    }

    private void copyReport() {
        if (!requireDescription()) return;
        saveDraft(false);
        ClipboardManager cm = (ClipboardManager)
                getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) {
            Toast.makeText(this, "Copying is not available "
                    + "on this phone.", Toast.LENGTH_LONG)
                    .show();
            return;
        }
        cm.setPrimaryClip(ClipData.newPlainText(subject(),
                reportText()));
        Toast.makeText(this, screenshotUri != null
                ? "Report text copied. A copied report cannot "
                        + "carry the screenshot \u2014 attach "
                        + "it in the app you paste into."
                : "Report copied. Paste it into any message "
                        + "or email.", Toast.LENGTH_LONG).show();
    }

    // -----------------------------------------------------
    // Screenshot picker

    private void pickScreenshot() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("image/*");
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(pick, REQ_SCREENSHOT);
        } catch (Exception e) {
            Toast.makeText(this, "No photo picker was found "
                    + "on this phone. The report works fine "
                    + "without a screenshot.",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode,
                                    int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SCREENSHOT
                || resultCode != RESULT_OK || data == null
                || data.getData() == null) {
            return;
        }
        screenshotUri = data.getData();
        try {
            // Keep read access so an offline draft can still
            // attach this screenshot when it is reopened.
            getContentResolver().takePersistableUriPermission(
                    screenshotUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        paintScreenshot();
        saveDraft(false);
    }

    private void paintScreenshot() {
        boolean has = screenshotUri != null;
        ivScreenshot.setVisibility(has ? View.VISIBLE
                : View.GONE);
        btnRemoveShot.setVisibility(has ? View.VISIBLE
                : View.GONE);
        btnAttach.setText(has ? "Choose a different screenshot"
                : "Attach a screenshot");
        if (has) {
            try {
                ivScreenshot.setImageURI(screenshotUri);
                tvScreenshotNote.setText("This screenshot "
                        + "will be attached. Check that nothing "
                        + "private is visible in it.");
            } catch (Exception e) {
                screenshotUri = null;
                ivScreenshot.setVisibility(View.GONE);
                btnRemoveShot.setVisibility(View.GONE);
                tvScreenshotNote.setText("That screenshot "
                        + "could not be opened any more, so it "
                        + "was removed from the report.");
            }
        } else {
            ivScreenshot.setImageURI(null);
            tvScreenshotNote.setText("Attach a picture only "
                    + "if it helps explain the problem. Check "
                    + "it first \u2014 whatever is visible in "
                    + "it is what gets sent.");
        }
    }

    // -----------------------------------------------------
    // Offline draft (this phone only)

    private SharedPreferences draftPrefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void saveDraft(boolean announce) {
        cleared = false;
        draftPrefs().edit()
                .putInt("type", typeIndex)
                .putString("summary",
                        etSummary.getText().toString())
                .putString("description",
                        etDescription.getText().toString())
                .putString("steps",
                        etSteps.getText().toString())
                .putString("contact",
                        etContact.getText().toString())
                .putString("screenshot", screenshotUri == null
                        ? "" : screenshotUri.toString())
                .putLong("savedAt", System.currentTimeMillis())
                .apply();
        if (announce) {
            tvStatus.setText("Draft saved on this phone. "
                    + "It works offline \u2014 come back and "
                    + "send it any time.");
            Toast.makeText(this, "Draft saved on this phone.",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void restoreDraft() {
        SharedPreferences p = draftPrefs();
        if (!p.contains("description")) return;
        typeIndex = Math.max(0, Math.min(
                ReportLogic.TYPES.length - 1,
                p.getInt("type", 0)));
        etSummary.setText(p.getString("summary", ""));
        etDescription.setText(p.getString("description", ""));
        etSteps.setText(p.getString("steps", ""));
        etContact.setText(p.getString("contact", ""));
        String shot = p.getString("screenshot", "");
        if (shot != null && !shot.isEmpty()) {
            screenshotUri = Uri.parse(shot);
        }
        long savedAt = p.getLong("savedAt", 0);
        if (hasContent() && savedAt > 0) {
            String when = new SimpleDateFormat(
                    "MMM d, h:mm a", Locale.getDefault())
                    .format(new Date(savedAt));
            tvStatus.setText("Draft restored \u2014 saved on "
                    + "this phone " + when + ".");
        }
    }

    private void clearDraft() {
        new AlertDialog.Builder(this)
                .setTitle("Clear this draft?")
                .setMessage("The report text and screenshot "
                        + "choice are removed from this phone. "
                        + "Anything you already sent stays "
                        + "sent.")
                .setPositiveButton("Clear draft", (d, w) -> {
                    cleared = true;
                    draftPrefs().edit().clear().apply();
                    typeIndex = 0;
                    etSummary.setText("");
                    etDescription.setText("");
                    etSteps.setText("");
                    etContact.setText("");
                    screenshotUri = null;
                    paintChips();
                    paintScreenshot();
                    tvStatus.setText("Draft cleared.");
                })
                .setNegativeButton("Keep it", null)
                .show();
    }

    // -----------------------------------------------------
    // Small view helpers (family style, theme attributes)

    private void paintChips() {
        for (int i = 0; i < typeChips.length; i++) {
            boolean on = i == typeIndex;
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(12));
            bg.setColor(on ? color(R.attr.appAccent)
                    : color(R.attr.appAccentSoft));
            typeChips[i].setBackground(bg);
            typeChips[i].setTextColor(on
                    ? color(R.attr.appAccentInk)
                    : color(R.attr.appInk));
            typeChips[i].setTypeface(null,
                    on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(color(R.attr.appSurface));
        card.setBackground(bg);
        card.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView label(String s) {
        TextView tv = text(s, 14, true, color(R.attr.appInk));
        tv.setPadding(0, dp(14), 0, dp(6));
        return tv;
    }

    private EditText field(String hint, int lines) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setTextSize(15);
        et.setTextColor(color(R.attr.appInk));
        et.setHintTextColor(color(R.attr.appInkSoft));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(color(R.attr.appBg));
        et.setBackground(bg);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (lines <= 1) {
            et.setSingleLine(true);
        } else {
            et.setMinLines(lines);
            et.setGravity(Gravity.TOP | Gravity.START);
            et.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        return et;
    }

    private Button primaryButton(String s) {
        Button b = button(s, color(R.attr.appAccentInk),
                color(R.attr.appAccent));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        b.setLayoutParams(lp);
        return b;
    }

    private Button softButton(String s) {
        Button b = button(s, color(R.attr.appAccent),
                color(R.attr.appAccentSoft));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private Button button(String s, int ink, int fill) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(ink);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(fill);
        b.setBackground(bg);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        return b;
    }

    private TextView text(String s, float size, boolean bold,
                          int ink) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(size);
        tv.setTextColor(ink);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        tv.setLineSpacing(0, 1.15f);
        return tv;
    }

    private int color(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics()
                .density + 0.5f);
    }
}
