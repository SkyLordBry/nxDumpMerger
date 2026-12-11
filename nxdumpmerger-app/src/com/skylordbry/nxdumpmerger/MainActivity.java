package com.skylordbry.nxdumpmerger;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;


import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final int REQ_PICK_PARTS = 1;
    private static final int REQ_PICK_OUTPUT = 2;

    private List<Uri> partUris = new ArrayList<>();
    private List<String> partNames = new ArrayList<>();
    private Uri outputFileUri;
    private String outputDisplayName = "merged";

    private TextView partsText;
    private TextView outputText;
    private TextView statusText;
    private ProgressBar progressBar;
    private Button mergeButton;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("nxDumpMerger 1.0.1");
        buildUI();
    }

    private void buildUI() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        TextView title = new TextView(this);
        title.setText("nxDumpMerger 1.0.1");
        title.setTextSize(22f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, 0, 0, 8);
        root.addView(title);

        TextView instr = new TextView(this);
        instr.setText("Select the dump part files (one or more). nxDumpMerger will merge them in name order.");
        instr.setTextSize(14f);
        instr.setPadding(0, 0, 0, 20);
        root.addView(instr);

        // ----- Parts section -----
        LinearLayout partsSection = new LinearLayout(this);
        partsSection.setOrientation(LinearLayout.VERTICAL);

        TextView partsLabel = new TextView(this);
        partsLabel.setText("Dump parts:");
        partsLabel.setTextSize(16f);
        partsSection.addView(partsLabel);

        LinearLayout partsRow = new LinearLayout(this);
        partsRow.setOrientation(LinearLayout.HORIZONTAL);

        partsText = new TextView(this);
        partsText.setText("(none)");
        partsText.setTextSize(14f);
        partsText.setSingleLine(true);
        partsText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMargins(0, 0, 8, 0);
        partsText.setLayoutParams(textLp);
        partsRow.addView(partsText);

        Button btnParts = new Button(this);
        btnParts.setText("Select parts...");
        btnParts.setOnClickListener(v -> pickParts());
        partsRow.addView(btnParts);
        partsSection.addView(partsRow);

        root.addView(partsSection);

        // ----- Output section -----
        LinearLayout outputSection = new LinearLayout(this);
        outputSection.setOrientation(LinearLayout.VERTICAL);

        TextView outputLabel = new TextView(this);
        outputLabel.setText("Output file:");
        outputLabel.setTextSize(16f);
        outputSection.addView(outputLabel);

        LinearLayout outputRow = new LinearLayout(this);
        outputRow.setOrientation(LinearLayout.HORIZONTAL);

        outputText = new TextView(this);
        outputText.setText("(none)");
        outputText.setTextSize(14f);
        outputText.setSingleLine(true);
        outputText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams outputTextLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        outputTextLp.setMargins(0, 0, 8, 0);
        outputText.setLayoutParams(outputTextLp);
        outputRow.addView(outputText);

        Button btnOutput = new Button(this);
        btnOutput.setText("Select file...");
        btnOutput.setOnClickListener(v -> pickOutputFile());
        outputRow.addView(btnOutput);
        outputSection.addView(outputRow);

        root.addView(outputSection);

        // ----- Buttons -----
        mergeButton = new Button(this);
        mergeButton.setText("Merge Dump");
        mergeButton.setTextSize(16f);
        mergeButton.setPadding(0, 12, 0, 12);
        mergeButton.setEnabled(false);
        mergeButton.setOnClickListener(v -> startMerge());
        root.addView(mergeButton);

        Button btnAbout = new Button(this);
        btnAbout.setText("About");
        btnAbout.setOnClickListener(v -> showAbout());
        root.addView(btnAbout);

        Button btnQuit = new Button(this);
        btnQuit.setText("Quit");
        btnQuit.setOnClickListener(v -> finish());
        root.addView(btnQuit);

        // ----- Progress -----
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setPadding(0, 20, 0, 0);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar);

        statusText = new TextView(this);
        statusText.setTextSize(13f);
        statusText.setPadding(0, 4, 0, 0);
        root.addView(statusText);

        setContentView(root);
    }

    private void pickParts() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, REQ_PICK_PARTS);
    }

    private void pickOutputFile() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, outputDisplayName);
        startActivityForResult(intent, REQ_PICK_OUTPUT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null) return;

        Uri uri = data.getData();
        if (requestCode == REQ_PICK_PARTS) {
            List<Uri> uris = new ArrayList<>();
            List<String> names = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null) {
                        uris.add(u);
                        names.add(getDisplayName(u));
                    }
                }
            } else if (uri != null) {
                uris.add(uri);
                names.add(getDisplayName(uri));
            }
            if (uris.isEmpty()) return;

            // Sort by display name so parts are in order (xc0, xc1, ... or .00, .01, ...)
            List<Map.Entry<String, Uri>> paired = new ArrayList<>();
            for (int i = 0; i < uris.size(); i++) paired.add(new AbstractMap.SimpleEntry<>(names.get(i), uris.get(i)));
            paired.sort(Comparator.comparing(Map.Entry::getKey, String::compareTo));

            partUris = new ArrayList<>();
            partNames = new ArrayList<>();
            for (Map.Entry<String, Uri> e : paired) {
                partNames.add(e.getKey());
                partUris.add(e.getValue());
            }

            outputDisplayName = guessOutputName(partNames);
            partsText.setText("Parts: " + partUris.size() + " \u2192 " + outputDisplayName);
            mergeButton.setEnabled(outputFileUri != null);
        } else if (requestCode == REQ_PICK_OUTPUT) {
            outputFileUri = uri;
            String seg = uri.getLastPathSegment();
            outputText.setText(seg != null ? seg : uri.toString());
            mergeButton.setEnabled(!partUris.isEmpty());
        }
    }

    private String getDisplayName(Uri uri) {
        if (uri == null) return "";
        String last = uri.getLastPathSegment();
        if (last != null && !last.isEmpty()) return last;
        return uri.toString();
    }

    /**
     * Guess the output file name from the selected part names, following nxDumpMerger conventions:
     *   file.xc0/xc1 ... -> file.xci
     *   file.xci.00/xci.01 ... -> file.xci
     *   file.ns0/ns1 ... -> file.nsp
     *   file.nsp.00/nsp.01 ... -> file.nsp
     *   numeric names (00, 01, ...) -> merged.nsp
     */
    private String guessOutputName(List<String> names) {
        if (names.isEmpty()) return "merged";

        // Check if all names are purely numeric (folder/00, folder/01, ... pattern)
        boolean allNumeric = true;
        for (String n : names) {
            if (!n.matches("^\\d+$")) { allNumeric = false; break; }
        }
        if (allNumeric) return "merged.nsp";

        // Try to extract a common base name and pattern from the first file
        String first = names.get(0);
        String base = null;
        String outputExt = null;

        // Pattern: base.xcN  -> base.xci
        Matcher m = Pattern.compile("^(.+)\\.xc\\d+$").matcher(first);
        if (m.matches()) { base = m.group(1); outputExt = ".xci"; }

        // Pattern: base.xci.NN -> base.xci
        if (base == null) {
            m = Pattern.compile("^(.+)\\.xci\\.\\d+$").matcher(first);
            if (m.matches()) { base = m.group(1); outputExt = ".xci"; }
        }

        // Pattern: base.nsN -> base.nsp
        if (base == null) {
            m = Pattern.compile("^(.+)\\.ns\\d+$").matcher(first);
            if (m.matches()) { base = m.group(1); outputExt = ".nsp"; }
        }

        // Pattern: base.nsp.NN -> base.nsp
        if (base == null) {
            m = Pattern.compile("^(.+)\\.nsp\\.\\d+$").matcher(first);
            if (m.matches()) { base = m.group(1); outputExt = ".nsp"; }
        }

        if (base != null) return base + outputExt;

        return "merged";
    }

    private void startMerge() {
        if (partUris.isEmpty() || outputFileUri == null) {
            showToast("Please select dump parts and an output file");
            return;
        }
        mergeButton.setEnabled(false);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.VISIBLE);
        statusText.setText("Merging...");

        executor.execute(this::runMerge);
    }

    private void runMerge() {
        try {
            long totalSize = 0;
            for (Uri uri : partUris) {
                try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
                    if (pfd != null) {
                        long sz = pfd.getStatSize();
                        if (sz >= 0) totalSize += sz;
                    }
                }
            }

            try (ParcelFileDescriptor outPfd = getContentResolver().openFileDescriptor(outputFileUri, "w")) {
                if (outPfd == null) throw new IOException("Cannot open output file for writing");
                FileOutputStream fos = new FileOutputStream(outPfd.getFileDescriptor());
                byte[] buffer = new byte[1024 * 1024]; // 1 MiB
                long written = 0;
                int partNum = 0;
                int totalParts = partUris.size();
                for (Uri uri : partUris) {
                    partNum++;
                    try (ParcelFileDescriptor inPfd = getContentResolver().openFileDescriptor(uri, "r");
                         FileInputStream fis = new FileInputStream(inPfd.getFileDescriptor())) {
                        if (inPfd == null) continue;
                        int read;
                        while ((read = fis.read(buffer)) != -1) {
                            fos.write(buffer, 0, read);
                            written += read;
                            final int progress = totalSize > 0
                                    ? (int) (written * 100 / totalSize)
                                    : 0;
                            final long cur = written;
                            final int pnum = partNum;
                            mainHandler.post(() -> {
                                progressBar.setProgress(Math.min(progress, 100));
                                statusText.setText("Part " + pnum + "/" + totalParts + " - " + cur + " bytes");
                            });
                        }
                    }
                }
                fos.flush();
            }

            mainHandler.post(() -> {
                progressBar.setVisibility(View.GONE);
                statusText.setText("Merge complete: " + outputDisplayName);
                mergeButton.setEnabled(true);
                showToast("Merge complete: " + outputDisplayName);
            });
        } catch (final Exception e) {
            mainHandler.post(() -> {
                progressBar.setVisibility(View.GONE);
                statusText.setText("Error: " + e.getMessage());
                mergeButton.setEnabled(true);
                showToast("Merge failed: " + e.getMessage());
            });
        }
    }

    private void showToast(final String msg) {
        mainHandler.post(() -> {
            Toast t = Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG);
            t.setGravity(Gravity.CENTER, 0, 0);
            t.show();
        });
    }

    private void showAbout() {
        AlertDialog.Builder d = new AlertDialog.Builder(this);
        d.setTitle("About nxDumpMerger");
        d.setMessage(
            "nxDumpMerger 1.0.1\n" +
            "Simple merger for Nintendo Switch dumped content (nxdumptool).\n\n" +
            "Select one or more dump part files and an output location, then tap Merge Dump.\n\n" +
            "Supported part name patterns:\n" +
            "  file.xc0, file.xc1, ...  ->  file.xci\n" +
            "  file.xci.00, file.xci.01, ...  ->  file.xci\n" +
            "  file.ns0, file.ns1, ...  ->  file.nsp\n" +
            "  file.nsp.00, file.nsp.01, ...  ->  file.nsp\n" +
            "  00, 01, 02, ...  ->  merged.nsp\n\n" +
            "Original by emiyl; Android port."
        );
        d.setPositiveButton("OK", null);
        d.show();
    }
}
