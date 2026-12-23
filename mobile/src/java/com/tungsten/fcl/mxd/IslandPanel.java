// SPDX-License-Identifier: GPL-3.0-only
package com.tungsten.fcl.mxd;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDialog;
import androidx.appcompat.widget.LinearLayoutCompat;

import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.MainActivity;
import com.tungsten.fcl.game.ModpackHelper;
import com.tungsten.fcl.setting.Accounts;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fcl.ui.TaskDialog;
import com.tungsten.fcl.ui.download.version.VersionInstallInfoPage;
import com.tungsten.fcl.util.TaskCancellationAction;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.task.TaskExecutor;
import com.tungsten.fclcore.task.TaskListener;

import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class IslandPanel {
    private static final String PREFS = "mengxindao";
    private static final String MODERN = "1.20.1";
    private static final String LEGACY = "1.16.5";
    private static final String PACK = "1.2.1";
    private final MainActivity activity;
    private final SharedPreferences settings;
    private final View panel;
    private final Button play;
    private boolean busy;

    public IslandPanel(LinearLayoutCompat slot) {
        activity = (MainActivity) slot.getContext();
        settings = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        slot.removeAllViews();
        slot.setGravity(Gravity.CENTER_VERTICAL);
        panel = LayoutInflater.from(activity).inflate(R.layout.mxd_home, slot, false);
        slot.addView(panel);
        slot.setVisibility(View.VISIBLE);
        play = panel.findViewById(R.id.mxd_play);
        play.setOnClickListener(v -> {
            if (settings.contains("host")) join();
            else edit();
        });
        panel.findViewById(R.id.mxd_change).setOnClickListener(v -> edit());
        refresh();
    }

    // Keep the endpoint out of shareable instance settings. Bind only to installs we completed.
    public static String serverFor(Context context, File root, String fallback) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean("installed:" + root.getAbsolutePath(), false)
                ? prefs.getString("host", fallback) : fallback;
    }

    // Do not install the adapter into mods. Only this launch with a local account uses it.
    public static List<String> jvmArgs(Context context, File root, boolean local, List<String> args) {
        if (!local || !root.getName().startsWith("Mengxindao-" + LEGACY + "-" + PACK)
                || serverFor(context, root, "").isEmpty() || !complete(root, LEGACY)) return args;
        File adapter = new File(context.getFilesDir(), "mengxindao-local16.jar");
        try (InputStream in = context.getAssets().open("mengxindao/local16.jar")) {
            Files.copy(in, adapter.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Could not prepare the 1.16.5 local profile", e);
        }
        List<String> result = new ArrayList<>(args);
        result.add("-Dfabric.addMods=" + adapter.getAbsolutePath());
        result.add("-Dmengxindao.localProfile=true");
        return result;
    }

    private String version() {
        return LEGACY.equals(settings.getString("version", MODERN)) ? LEGACY : MODERN;
    }

    private void refresh() {
        boolean saved = settings.contains("host");
        TextView label = panel.findViewById(R.id.mxd_version);
        label.setText("FABRIC    /    " + version());
        TextView status = panel.findViewById(R.id.mxd_status);
        status.setText(saved ? R.string.mxd_ready : R.string.mxd_first);
        play.setText(saved ? R.string.mxd_join : R.string.mxd_setup);
        panel.findViewById(R.id.mxd_change).setVisibility(saved ? View.VISIBLE : View.GONE);
    }

    private void edit() {
        View form = activity.getLayoutInflater().inflate(R.layout.mxd_edit, null);
        EditText host = form.findViewById(R.id.mxd_host);
        host.setText(settings.getString("host", ""));
        RadioGroup choice = form.findViewById(R.id.mxd_choice);
        choice.check(LEGACY.equals(version()) ? R.id.mxd_legacy : R.id.mxd_modern);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.mxd_settings).setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.mxd_save, null)
                .setPositiveButton(R.string.mxd_connect, null).create();
        dialog.show();
        View.OnClickListener save = v -> {
            String address;
            try {
                address = Endpoint.parse(host.getText().toString());
            } catch (IllegalArgumentException ex) {
                host.setError(activity.getString(R.string.mxd_error));
                host.requestFocus();
                return;
            }
            String mc = choice.getCheckedRadioButtonId() == R.id.mxd_legacy ? LEGACY : MODERN;
            settings.edit().putString("host", address).putString("version", mc).apply();
            refresh();
            dialog.dismiss();
            if (v == dialog.getButton(AlertDialog.BUTTON_POSITIVE)) join();
        };
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(save);
    }

    private void message(int id) {
        Toast.makeText(activity, id, Toast.LENGTH_LONG).show();
    }

    private void join() {
        if (busy) return;
        if (Accounts.getSelectedAccount() == null) {
            message(R.string.mxd_account);
            activity.findViewById(R.id.account).performClick();
            return;
        }
        Profile profile = Profiles.getSelectedProfile();
        var repo = profile.getRepository();
        if (!repo.isLoaded()) {
            message(R.string.version_loading);
            return;
        }
        String mc = version();
        String base = "Mengxindao-" + mc + "-" + PACK;
        for (int i = 0; i < 100; i++) {
            String id = i == 0 ? base : base + "-" + i;
            File root = repo.getVersionRoot(id);
            if (repo.hasVersion(id) && settings.getBoolean("installed:" + root.getAbsolutePath(), false)
                    && complete(root, mc)) {
                launch(profile, id);
                return;
            }
        }
        // Never overwrite another instance or treat a failed download as a successful install.
        for (int i = 0; i < 100; i++) {
            String id = i == 0 ? base : base + "-" + i;
            if (!repo.hasVersion(id) && !repo.getVersionRoot(id).exists()) {
                install(profile, id, mc);
                return;
            }
        }
        message(R.string.mxd_fail);
    }

    private static boolean complete(File root, String mc) {
        return new File(root, "mods/MengXinBingoUI-" + mc + ".jar").isFile()
                && new File(root, "modpack.cfg").isFile();
    }

    private void launch(Profile profile, String id) {
        if (Profiles.getSelectedProfile() != profile) return;
        profile.setSelectedVersion(id);
        activity.launchVersion(id);
    }

    private void install(Profile profile, String id, String mc) {
        busy = true;
        play.setEnabled(false);
        TaskDialog dialog = new TaskDialog(activity, new TaskCancellationAction(AppCompatDialog::dismiss));
        dialog.setTitle(activity.getString(R.string.install_modpack));
        Task<?> task = Task.supplyAsync(() -> {
            File file = new File(activity.getCacheDir(), id + ".mrpack");
            try (InputStream in = activity.getAssets().open("mengxindao/" + mc + ".mrpack")) {
                Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return file;
        }).thenComposeAsync(file -> ModpackHelper.getInstallTask(profile, file, id,
                ModpackHelper.readModpackManifest(file.toPath(), StandardCharsets.UTF_8)));
        TaskExecutor executor = task.executor(new TaskListener() {
            @Override
            public void onStop(boolean success, TaskExecutor finished) {
                Schedulers.androidUIThread().execute(() -> {
                    File root = profile.getRepository().getVersionRoot(id);
                    boolean ready = success && profile.getRepository().hasVersion(id) && complete(root, mc);
                    if (ready) settings.edit().putBoolean("installed:" + root.getAbsolutePath(), true).apply();
                    if (activity.isDestroyed() || activity.isFinishing()) return;
                    busy = false;
                    play.setEnabled(true);
                    if (ready) launch(profile, id);
                    else if (finished.getException() != null)
                        VersionInstallInfoPage.alertFailureMessage(activity, finished.getException(), () -> {});
                    else if (success) message(R.string.mxd_fail);
                });
            }
        });
        dialog.setExecutor(executor);
        dialog.show();
        executor.start();
    }
}
