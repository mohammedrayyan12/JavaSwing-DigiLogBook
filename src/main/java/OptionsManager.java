import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;

public class OptionsManager {

    public static void createConfigurationTableLocal(String JDBC_URL_local) {
        String confTable = ConfigLoader.config.getProperty("CONFIGURATION_TABLE");

        // SQLite uses INTEGER PRIMARY KEY AUTOINCREMENT instead of SERIAL 
        // SQLite uses DATETIME instead of TIMESTAMP WITH TIME ZONE
        // SQLite uses CURRENT_TIMESTAMP instead of NOW()
        String sql = "CREATE TABLE IF NOT EXISTS " + confTable + " (" +
                    " id INTEGER PRIMARY KEY AUTOINCREMENT," + 
                    " category TEXT NOT NULL," + 
                    " item_value TEXT NOT NULL," + 
                    " created_at DATETIME DEFAULT CURRENT_TIMESTAMP," + 
                    " UNIQUE(category, item_value)" + 
                    ");";

        try (Connection conn = DriverManager.getConnection(JDBC_URL_local);
            Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
            System.out.println("✓ Local Configuration Table initialized.");
        } catch (SQLException e) {
            System.err.println("\u26A0 CRITICAL: FAILED TO CREATE LOCAL CONFIGURATION TABLE");
            e.printStackTrace();
        }
    }

    public static void createRecordsTableLocal(Connection localConn) {
        String localTable = ConfigLoader.config.getProperty("LOCAL_TABLE");
        try (Statement stmt = localConn.createStatement()) {
            // 1. Create Table if not exist
            stmt.executeUpdate("CREATE TABLE IF NOT EXISTS " + localTable + " (" +
                    "session_id TEXT PRIMARY KEY, " +
                    "login_time TEXT, " +
                    "logout_time TEXT, " +
                    "usn TEXT, " +
                    "name TEXT, " +
                    "details TEXT" + // JSON stored as TEXT in SQLite
                    ");");

            // 2. Add the Index for each category (Fast seaching => Binary Search)
            for (String category : DataPlace.configMap.keySet()) {
                // unique name for each index
                String indexName = "idx_details_" + category;
                
                String indexSql = "CREATE INDEX IF NOT EXISTS " + indexName + 
                                " ON " + localTable + " (json_extract(details, '$." + category + "'));";
                
                stmt.executeUpdate(indexSql);
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    /*
    Update OptionsData
    */
    public static List<String> getCategoryItems(String category) {
        List<String> items = new ArrayList<>();
        String confTable = ConfigLoader.config.getProperty("CONFIGURATION_TABLE");
        
        // Use PreparedStatement to handle the quotes and prevent SQL injection automatically
        String sql = "SELECT item_value FROM " + confTable + " WHERE category = ?";
        
        try (Connection localCon = DriverManager.getConnection(ConfigLoader.getLocalDBUrl());
            PreparedStatement pstmt = localCon.prepareStatement(sql)) {
            
            pstmt.setString(1, category);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    items.add(rs.getString("item_value"));
                }
            }
        } catch (SQLException e) {
            System.err.println("Error fetching items for category: " + category);
            e.printStackTrace();
        }
        items.sort(HelperFunctions.NATURAL_ORDER);
        return items;
    }    

    public static void saveCategoryItems(String category, Set<String> toAdd, Set<String> toDelete) {
        String confTable = ConfigLoader.config.getProperty("CONFIGURATION_TABLE");
        
        try (Connection localCon = DriverManager.getConnection(ConfigLoader.getLocalDBUrl())) {
            localCon.setAutoCommit(false);

            // Deletion
            if (!toDelete.isEmpty()) {
                String deleteSql = "DELETE FROM " + confTable + " WHERE category = ? AND item_value = ?";
                try (PreparedStatement deleteStmt = localCon.prepareStatement(deleteSql)) {
                    for (String item : toDelete) {
                        deleteStmt.setString(1, category);
                        deleteStmt.setString(2, item.toUpperCase());
                        deleteStmt.addBatch();
                    }
                    deleteStmt.executeBatch();
                }
            }

            // Insertion
            if (!toAdd.isEmpty()) {
                String insertSql = "INSERT OR IGNORE INTO " + confTable + " (category, item_value) VALUES (?, ?)";
                try (PreparedStatement localStm = localCon.prepareStatement(insertSql)) {
                    for (String option : toAdd) {
                        localStm.setString(1, category);
                        localStm.setString(2, option.toUpperCase());
                        localStm.addBatch();
                    }
                    localStm.executeBatch();
                }
            }
            
            localCon.commit(); 
            System.out.println("✓ Local " + category + " updated. Added: " + toAdd.size() + ", Removed: " + toDelete.size());

            // Sync cloud
            if (Boolean.parseBoolean(ConfigLoader.config.getProperty("CLOUD_DB_VERIFIED", "false"))) syncConfiguration(category, toAdd, toDelete);
            else { 
                String json = new Gson().toJson(Map.of(
                    "category", category,
                    "toAdd", toAdd,
                    "toDelete", toDelete
                ));
                String currentQueue = ConfigLoader.config.getProperty("pending.sync", "");
                    
                // Use "|||" as a separator between JSON objects
                if (!currentQueue.isEmpty()) {
                    currentQueue += "|||"; 
                }
                currentQueue += json; 

                ConfigLoader.config.setProperty("pending.sync", currentQueue);
                ConfigLoader.saveProperties();
            }
            
        } catch (SQLException e) {
            System.err.println("Failed to save category items locally.");
            e.printStackTrace();
        }

        // Update global memory map
        DataPlace.configMap = HelperFunctions.loadConfigMap(ConfigLoader.getLocalDBUrl());
    }

    public static void syncConfiguration(String category, Set<String> itemsToAdd, Set<String> itemsToDelete) {
        String json = new Gson().toJson(Map.of(
            "category", category,
            "toAdd", itemsToAdd,
            "toDelete", itemsToDelete
        ));

        if (!itemsToAdd.isEmpty() || !itemsToDelete.isEmpty()) {
            new Thread(() -> {
                try {
                    Object response = CloudAPI.callEdgeFunction("sync-categories", json);
                    if (response == null) throw new Exception("Cloud rejected the sync.");
                    
                    System.out.println("✓ Cloud Sync Successful for " + category);
                } catch (Exception ex) {
                    // If it fails, save in config file
                    String currentQueue = ConfigLoader.config.getProperty("pending.sync", "");
                    
                    // Use "|||" as a separator between JSON objects
                    if (!currentQueue.isEmpty()) {
                        currentQueue += "|||"; 
                    }
                    currentQueue += json; 

                    ConfigLoader.config.setProperty("pending.sync", currentQueue);
                    ConfigLoader.saveProperties();

                    // pop an error back on the UI thread
                    HelperFunctions.showSyncStatusDialog(
                        null,
                        "Cloud sync failed for " + category + ". Local changes saved.", 
                        javax.swing.JOptionPane.WARNING_MESSAGE
                    );
                    ex.printStackTrace();
                }
            }).start();
            syncPendingConfigurations(); // sync pending 
        }
    }
    public static void syncPendingConfigurations() {
        String pending = ConfigLoader.config.getProperty("pending.sync", "");
        if (pending.isEmpty()) return;

        // Convert "{...}|||{...}" into "[{...},{...}]"
        String jsonArray = "[" + pending.replace("|||", ",") + "]";

        new Thread(() -> {
            try {
                if (Boolean.parseBoolean(ConfigLoader.config.getProperty("CLOUD_DB_VERIFIED", "false"))) {
                    // Send the whole array
                    Object response = CloudAPI.callEdgeFunction("sync-categories", jsonArray);

                    if (response != null) {
                        // Successfully synced, clear the queue 
                        ConfigLoader.config.setProperty("pending.sync", "");
                        ConfigLoader.saveProperties();
                        System.out.println("✓ Pending cloud sync resolved.");
                    }
                }
            } catch (Exception e) {
                System.err.println("Cloud still unreachable. Keeping pending sync.");
                e.printStackTrace();
            }
        }).start();
    }
}
