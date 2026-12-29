import java.io.BufferedWriter;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;

import javax.swing.JOptionPane;

class ConfigLoader {

    // A single, static instance of Properties accessible application-wide
    static final Properties config = new Properties();
    private static final Object CONFIG_LOCK = new Object();

    // --- Persistence Setup (Safe Location ) ---
    private static final String APP_DIR_NAME = "DigiLogBook";
    private static final String CONFIG_FILE_NAME = "config.properties";

    protected static final Path CONFIG_DIR_PATH = Paths.get(System.getProperty("user.home"), "." + APP_DIR_NAME);
    private static final Path CONFIG_FILE_PATH = CONFIG_DIR_PATH.resolve(CONFIG_FILE_NAME);
    
    // The internal name of the template file inside the JAR
    private static final String CONFIG_TEMPLATE_NAME = "config.properties";

    static {
        File persistentConfigFile = CONFIG_FILE_PATH.toFile(); 

        System.out.println("Checking for persistent config file");

        // --- PHASE 1: Try to read the persistent (user-edited) file ---
        if (persistentConfigFile.exists()) {
            try (FileReader reader = new FileReader(persistentConfigFile)) {
                config.load(reader);
                System.out.println("Persistent configuration loaded successfully.");
            } catch (IOException e) {
                // If we found it but couldn't read it (e.g., permissions issue)
                System.err.println("Error reading existing persistent config file: " + e.getMessage());
            }
        } else {
            // --- PHASE 2: If persistent file is missing, load the default template ---
            System.out.println("Persistent file not found. Loading default template.");
            
            // USE CLASSLOADER for reading the resource from inside the JAR
            try (InputStream templateStream = ConfigLoader.class.getClassLoader().getResourceAsStream(CONFIG_TEMPLATE_NAME)) {
                
                if (templateStream == null) {
                    throw new FileNotFoundException("\u26A0 CRITICAL: Default template file " +  CONFIG_TEMPLATE_NAME + " not found inside the application!");
                } else {
                    config.load(templateStream);
                    System.out.println("Default configuration loaded successfully.");
                    
                    // Immediately create the persistent file based on the template content
                    saveProperties();
                    System.out.println("New persistent config file created from deafult template.");
                }

            } catch (IOException e) {
                System.err.println("Error reading template or creating new file: " + e.getMessage());
            }
        }

        // ---- PHASE 3: Initialise Database if not exist ---
        File dbFile = CONFIG_DIR_PATH.resolve(config.getProperty("JDBC_URL_local")).toFile();
        
        if (!dbFile.exists()) {
            System.out.println("First run detected: Initializing Database...");

            // Initialize the SQLite table structure
            OptionsManager.createConfigurationTableLocal(getLocalDBUrl()); 

            // Use capitalized keys to match your JComboBox headers and JSON extraction logic
            OptionsManager.saveCategoryItems("Subject", new HashSet<>(List.of("1.1 BXLX101 {cs,is}","1.2 BXLX102 {ai,cd}","1.3 BXXX3L3 {ec}","1.5 BXXX5L5 {cv, me}", "OTHERS")), new HashSet<>());
            OptionsManager.saveCategoryItems("Department", new HashSet<>(List.of("CSE (cs)","ISE (is)","AIML (ai)","DS (cd)","ECE (ec)","MECH (me)","CIVIL (cv)")), new HashSet<>());
            OptionsManager.saveCategoryItems("Batch", new HashSet<>(List.of("I", "II")), new HashSet<>());
            OptionsManager.saveCategoryItems("Sem", new HashSet<>(List.of("1","2","3","4","5","6","7","8")), new HashSet<>());
            OptionsManager.saveCategoryItems("SysNo", new HashSet<>(List.of("M-11","M-12","M-13","M-14","M-15","M-16","M-17","M-18","M-19","M-20")), new HashSet<>());
            OptionsManager.saveCategoryItems("LabName", new HashSet<>(List.of("314","205 A","304","309","205 B")), new HashSet<>());
            
            // Refresh the memory map immediately so the UI is ready
            DataPlace.configMap = HelperFunctions.loadConfigMap(getLocalDBUrl());
        } 
    }

    /*
    Delete Application Folder created.
     */
    public static void deleteConfigFolder(Path path) {
        if (!Files.exists(path)) {
            System.out.println("No configuration folder found at: " + path);
            return;
        }
        try {
            Files.walk(path)
                .sorted(Comparator.reverseOrder()) // Delete children before parents
                .map(Path::toFile)
                .forEach(File::delete);
            System.out.println("\u26A0 CRITICAL: Deleted Application Configuration Folder");
        } catch (IOException e) {
            e.printStackTrace();
            System.out.println("Failed to delete Application Configuration Folder");
        }
    }

    /**
     * Saves the current state of the properties object to the config file.
     */
    public static void saveProperties() {

        synchronized (CONFIG_LOCK) {
            try (BufferedWriter writer = Files.newBufferedWriter(
                    CONFIG_FILE_PATH, StandardCharsets.UTF_8)) {
                config.store(writer, "Configuration settings updated by user interface");
            } catch (IOException ioException) {
                ioException.printStackTrace();
                JOptionPane.showMessageDialog(
                        null,
                        "Failed to write config file.",
                        "File Save Error",
                        JOptionPane.ERROR_MESSAGE
                );
            }
        }
    }
    
    /**
     * Centralized method to update and save all cloud DB properties.
     */
    public static void saveCloudDbConfig(String url, String key,String adminKey, boolean verified) {
        config.setProperty("project.url", url);
        config.setProperty("anon.key", key);
        config.setProperty("server.header", adminKey); 
        config.setProperty("CLOUD_DB_VERIFIED", String.valueOf(verified));
        saveProperties();
    }

    public static LocalDate getLocalLastRunDate() {
        String dateStr = config.getProperty("local.auto.delete.last.run.date");
        if (dateStr == null) {
            return null;
        }
        return LocalDate.parse(dateStr);
    }

    public static String getLocalDBUrl() {
        final String DB_FILE_NAME = config.getProperty("JDBC_URL_local");

        return "jdbc:sqlite:" + CONFIG_DIR_PATH.resolve(DB_FILE_NAME).toString();
    }

    public static String getAnonKey() {
        return config.getProperty("anon.key");
    }

    public static String getProjectUrl() {
        return config.getProperty("project.url");
    }

    public static void setVersion(String type, String version) {
        if (version == null) {
            config.remove(type);
        } else {
            config.setProperty(type, version);
        }
        saveProperties();;
    }
    
    public static void setLocalLastRunDateToNow() {
        config.setProperty("local.auto.delete.last.run.date", LocalDate.now().toString());
        saveProperties();
    }

    public static LocalDate getCloudLastRunDate() {
        String dateStr = config.getProperty("cloud.auto.delete.last.run.date");
        if (dateStr == null) {
            return null;
        }
        return LocalDate.parse(dateStr);
    }

    public static void setCloudLastRunDateToNow() {
        config.setProperty("cloud.auto.delete.last.run.date", LocalDate.now().toString());
        saveProperties();
    }
    
    public static void setAutoSaveDirectory(String location) {
        config.setProperty("auto.save.records.directory", location);
        saveProperties();
    }

    public static void setAutoDeleteDuration(String property,String duration) {
        config.setProperty(property, duration);
        saveProperties();
    }

    public static void setAutoSaveFeature(String property, String isSelected) {
        config.setProperty(property, isSelected);
        saveProperties();
    }

}
