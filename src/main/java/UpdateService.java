import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dialog;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;

import java.time.Duration;
import java.time.Instant;

import java.util.HexFormat;
import java.util.prefs.Preferences;
import java.util.prefs.BackingStoreException;

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class UpdateService {

    private final static String RELEASE_API = ConfigLoader.config.getProperty("release.api");
    private final static String os = System.getProperty("os.name").toLowerCase();
    
    public  static final Preferences prefs = Preferences.userRoot().node("/myapp/digilogbook");
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(12))
            .build();

    
    private static Path targetPath; 
    private static JsonArray assets;
    private static String cVersion = ConfigLoader.config.getProperty("version", null);
    private static String nVersion;
    private static Duration expiryCache = Duration.ofHours(1); 

    private static JFrame jf;
    private static JLabel label;

    public static void update(JFrame jfP) {
        // parent componenet
        jf = jfP;

        boolean toUpdate = checkUpdate();

        if (!toUpdate) {
            return;
        }
        
        // Update available, confirmation to download
        int isDownload = JOptionPane.showConfirmDialog(
            jf,
            "Version: " + cVersion + "\n\nNew Update Available (" + nVersion +  ").\nDo u want to update it?", 
            "Update Status",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.INFORMATION_MESSAGE
        );

        if (isDownload == JOptionPane.YES_OPTION) {
            boolean succceded = downloadLatestRelease();

            if (succceded) {
                // cVersion to nVersion
                ConfigLoader.setVersion("version", nVersion);

                // to open release notes on update
                prefs.putBoolean("newUpdate", succceded);

                prefs.remove("releaseAssets");

                try {
                    applyUpdateAndRestart(targetPath);
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(
                        jf, 
                        "Update installed, failed to reconfigure\n" + "Error: " + e.getMessage(),
                        "Update Issue" ,
                        JOptionPane.WARNING_MESSAGE
                    );
                }   
            }
        } else {
            if (assets != null) {
                prefs.put("releaseAssets", assets.toString());
            }
        }
    }

    private static boolean checkUpdate() {

        if (cVersion == null) {
            JOptionPane.showMessageDialog(
                jf,
                "Error fetching Current Version.",
                "Version Error",
                JOptionPane.ERROR_MESSAGE
            );

            return false;
        }

        String cacheVersion = ExpiringPrefs.getIfValid("cache.version");
        // cache exists 
        if (cacheVersion != null) {
            System.out.println("Checking update through cache");

            if (!cacheVersion.equals(cVersion)) {
                nVersion = cacheVersion;

                //requires updates
                return true;
            }
            else {
                JOptionPane.showMessageDialog(
                    jf,
                    "Version: " + cacheVersion + "\n\nThe application is already at the latest version.",
                    "Update Status",
                    JOptionPane.INFORMATION_MESSAGE
                );
                return  false;
            }
        }

        System.out.println("Cache Expired, fetching update through API");

        nVersion = getNewVersion();

        // Internet issues or response not received
        if (nVersion == null) {
            JOptionPane.showMessageDialog(
                jf,
                "Current Version: "+ cVersion + "\n\nError fetching new updates.",
                "Update Error",
                JOptionPane.ERROR_MESSAGE
            );

            return false;
        }
        
        // cache version
        System.out.println("Caching version");
        ExpiringPrefs.putWithTtl("cache.version", nVersion, expiryCache);

        if (cVersion.equals(nVersion)) {
            JOptionPane.showMessageDialog(
                jf,
                "Version: " + nVersion + "\n\nThe application is already at the latest version.",
                "Update Status",
                JOptionPane.INFORMATION_MESSAGE
            );

            return false;
        }

        // requires update
        return true;
    }

    private static String getNewVersion() {
        String savedEtag = prefs.get("github_release_etag", null);

        try {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(RELEASE_API))
                .timeout(Duration.ofSeconds(12));

            // send saved ETag if exists
            if (savedEtag != null) {
                reqBuilder.header("If-None-Match", savedEtag);
            }

            HttpResponse<String> response = CLIENT.sendAsync(reqBuilder.build(), BodyHandlers.ofString()).join();

            // 304 Not Modified
            if (response.statusCode() == 304) {
                System.out.println("GitHub 304: No new update: " + cVersion);
                return cVersion;
            }

             // 200 OK -> New release or first-time check, parse JSON and return new version
            if (response.statusCode() == 200) {
                String apiResBody = response.body();

                JsonObject root = JsonParser.parseString(apiResBody).getAsJsonObject();

                nVersion = root.get("tag_name").getAsString();
                assets = root.getAsJsonArray("assets");

                // save new ETag for future checks
                response.headers().firstValue("ETag").ifPresent(newEtag -> {
                    prefs.put("github_release_etag", newEtag);
                });

                System.out.println("GitHub 200: Fetched version " + nVersion);
            }

            // Rate limit exceeded (403/429) or server error
            System.err.println("GitHub API status: " + response.statusCode());

        } catch (Exception e){
            e.printStackTrace();
        }

        return nVersion;
    }

    private static boolean downloadLatestRelease() {

        final boolean[] success = {false};

        // Progress bar
        JDialog upateDialog = new JDialog(jf, "Updating...", Dialog.ModalityType.APPLICATION_MODAL);
        upateDialog.setUndecorated(true);
        
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        
        label = new JLabel("\u2913 Updating... Please wait.", JLabel.CENTER);
        JProgressBar dPer = new JProgressBar();

        panel.add(label, BorderLayout.NORTH);
        panel.add(dPer, BorderLayout.CENTER);
        panel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Color.GRAY, 2),
            BorderFactory.createEmptyBorder(20, 20, 20, 20)
        ));
        
        upateDialog.add(panel);
        upateDialog.pack();
        upateDialog.setLocationRelativeTo(jf);  

        SwingWorker<Void, Integer> worker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws Exception {
                if (assets == null) {
                    String sAssets = prefs.get("releaseAssets", null);
                    if (sAssets == null) {
                        String errMsg = "Metadata missing to update \nTry again";
                        ExpiringPrefs.remove("cache.version");
                        System.err.println(errMsg);
                        throw new Exception(errMsg);
                    }
                    assets = JsonParser.parseString(sAssets).getAsJsonArray();
                }

                String defaultExtension = ".jar";
                String targetExtension = os.contains("win") ? ".exe" : defaultExtension;

                // download file metadata
                JsonObject asset = null;
                String downloadUrl = null;

                JsonObject defaultAsset = null;
                String defaultDownloadUrl = null;
                String appName = "DigiLogBook.jar";
                long size = -1L;

                for (JsonElement in: assets) {
                    asset = in.getAsJsonObject();
                    appName = asset.get("name").getAsString().toLowerCase();

                    if (appName.endsWith(defaultExtension)) {
                        defaultAsset = asset;
                        defaultDownloadUrl = asset.get("browser_download_url").getAsString();
                        size = asset.get("size").getAsLong();

                        if (targetExtension.equals(defaultExtension)) {
                            downloadUrl = defaultDownloadUrl;
                            break;
                        }
                    }

                    if (appName.endsWith(targetExtension)) {
                        downloadUrl = asset.get("browser_download_url").getAsString();
                        size = asset.get("size").getAsLong();
                        break;
                    }

                }

                if (downloadUrl == null && defaultDownloadUrl != null) {
                    asset = defaultAsset;

                    int withDefault = JOptionPane.showConfirmDialog(
                        jf, 
                        targetExtension + " not found\nContinue with " + defaultExtension + " file instead ?",
                        "File not found", 
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE
                    );

                    if (withDefault != JOptionPane.YES_OPTION) {
                        throw new Exception("Aborting Update");
                    }

                    downloadUrl = defaultDownloadUrl;
                }

                if (downloadUrl == null || downloadUrl.isBlank()) {
                    throw new IllegalStateException("No valid download file available for update.");
                }

                targetPath = ConfigLoader.CONFIG_DIR_PATH.resolve(appName);

                String trueHashFile = asset.get("digest").getAsString().replace("sha256:", "");
                
                SwingUtilities.invokeLater(()-> {
                    dPer.setIndeterminate(false);
                    dPer.setMinimum(0);
                    dPer.setMaximum(100);
                    dPer.setStringPainted(true); // Shows "45%" inside the bar
                });

                HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(downloadUrl))
                    .timeout(Duration.ofSeconds(90)) // 1.5 minutes to download
                    .build();

                System.out.println("New Version downloading");

                // for hash check
                MessageDigest digest = MessageDigest.getInstance("SHA-256");

                int lastPercent = -1;

                HttpResponse<InputStream> response = CLIENT.sendAsync(request, BodyHandlers.ofInputStream())
                                                        .join();

                if (response.statusCode() == 200) {
                    long totalBytesRead = 0;
                    byte[] buffer = new byte[32768]; // 32 KB chunk

                    try (InputStream in = response.body();
                        OutputStream out = Files.newOutputStream(targetPath)) {

                        int bytesRead;
                        while ((bytesRead = in.read(buffer)) != -1) {
                            out.write(buffer, 0, bytesRead);
                            digest.update(buffer, 0, bytesRead); // Hash each chunk on the fly
                            totalBytesRead += bytesRead;

                            if (size > 0) {
                                int percent = (int) ((totalBytesRead * 100L) / size);
                                if (percent != lastPercent) { // only notify UI 100 times total
                                    lastPercent = percent;
                                    publish(percent); // send updated value
                                }
                            }
                        }

                    }

                    // verify SHA-256 after download finishes
                    String calculatedHashFile = HexFormat.of().formatHex(digest.digest());

                    if (!calculatedHashFile.equals(trueHashFile)) {
                        throw new Exception("Corrupted file recived, aborting update");
                    }

                } else {
                    String msg = "Download failed with HTTP status: " + response.statusCode();
                    System.err.println(msg);
                    throw new Exception(msg);
                }

                return null;
            }

            @Override
            protected void process(java.util.List<Integer> chunks) {
                dPer.setValue(chunks.get(chunks.size() - 1));
            }

            @Override
            protected void done() {
                upateDialog.dispose();
                try {
                    // retrieves return value OR throws exception from doInBackground()
                    get();
                    success[0] = true;
                } catch (Exception e) {
                    try {
                        if (targetPath != null)
                            Files.deleteIfExists(targetPath);
                    } catch (IOException e1) {
                        e1.printStackTrace();
                    }
                    System.out.println(e.getCause());
                    JOptionPane.showMessageDialog(
                        jf, 
                        "Error: " + e.getMessage(),
                        "Update Failed" ,
                        JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };

        worker.execute();

        upateDialog.setVisible(true);

        return success[0];
    }

    // Swapping files and restarting
    private static void applyUpdateAndRestart(Path downloadedFile) throws Exception {
        if (downloadedFile == null) {
            throw new Exception("Target Path cannot be null");
        }

        boolean isWindows = os.contains("win");

        // file location of currently running application ]
        Path currentAppPath = getRunningAppPath(isWindows);

        if (isWindows) {
            // Create update.bat (windows)
            Path batScript = downloadedFile.getParent().resolve("update.bat");
            // 30 attempts
            String scriptContent = String.join("\r\n",
                "@echo off",
                "set /a attempts=0",
                ":retry",
                "if %attempts% geq 30 goto fail",
                "set /a attempts+=1",
                "timeout /t 1 /nobreak > nul",
                "move /Y \"" + downloadedFile.toAbsolutePath() + "\" \"" + currentAppPath.toAbsolutePath() + "\" > nul 2>&1",
                "if errorlevel 1 goto retry",
                "start \"\" \"" + currentAppPath.toAbsolutePath() + "\"",
                "del \"%~f0\"",
                ":fail",
                "del \"%~f0\""
            );
            Files.writeString(batScript, scriptContent);

            // Run detached and exit immediately so Windows releases the .exe file lock
            new ProcessBuilder("cmd.exe", "/c", "start", "/min", "", batScript.toAbsolutePath().toString()).start();
            System.exit(0);

        } else {
            // Create update.sh (Unix)
            Path shScript = downloadedFile.getParent().resolve("update.sh");
            // 30 attempts
            String scriptContent = String.join("\n",
                "#!/bin/bash",
                "attempts=0",
                "while [ \"$attempts\" -lt 30 ]; do",
                "    attempts=$((attempts + 1))",
                "    sleep 1",
                "    if mv -f \"" + downloadedFile.toAbsolutePath() + "\" \"" + currentAppPath.toAbsolutePath() + "\" >/dev/null 2>&1; then",
                "        chmod +x \"" + currentAppPath.toAbsolutePath() + "\"",
                "        nohup java -jar \"" + currentAppPath.toAbsolutePath() + "\" >/dev/null 2>&1 &",
                "        break",
                "    fi",
                "done",
                "rm -- \"$0\""
            );
            Files.writeString(shScript, scriptContent);
            shScript.toFile().setExecutable(true);

            // Run detached and exit
            new ProcessBuilder("bash", shScript.toAbsolutePath().toString()).start();
            System.exit(0);
        }
    }

    private static Path getRunningAppPath(boolean isWindows) throws Exception {
        String cmd = ProcessHandle.current().info().command().orElse("");
        if (isWindows && cmd.toLowerCase().endsWith(".exe") && !cmd.toLowerCase().endsWith("java.exe") && !cmd.toLowerCase().endsWith("javaw.exe")) {
            return Paths.get(cmd);
        }
        return Paths.get(UpdateService.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}


class ExpiringPrefs {
    private static final Preferences PREFS = Preferences.userRoot().node("/myapp/digilogbook");    
    private static final String EXPIRY_SUFFIX = "_expiresAt";

    public static void putWithTtl(String key, String value, Duration ttl) {
        long expiresAt = Instant.now().plus(ttl).toEpochMilli();
        PREFS.put(key, value);
        PREFS.putLong(key + EXPIRY_SUFFIX, expiresAt);
    }

    public static String getIfValid(String key) {
        String value = PREFS.get(key, null);
        if (value == null) {
            return null;
        }

        long expiresAt = PREFS.getLong(key + EXPIRY_SUFFIX, -1L);
        if (expiresAt < 0 || Instant.now().toEpochMilli() >= expiresAt) {
            remove(key);
            return null;
        }

        return value;
    }

    public static void remove(String key) {
        PREFS.remove(key);
        PREFS.remove(key + EXPIRY_SUFFIX);
    }

    public static void deleteAppPrefs() throws BackingStoreException {
        PREFS.clear();       // removes keys on node
        PREFS.removeNode();  // removes the  node itself
        Preferences.userRoot().flush();
    }

}
