import java.net.*;
import java.net.http.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import javax.swing.JOptionPane;

// JSON parsing
import com.google.gson.Gson;
import java.awt.Component;
import java.lang.reflect.Type;
import com.google.gson.reflect.TypeToken;


class CloudAPI {
    
    public static boolean verifyConnection(String URL, String anonKey, String adminKey) {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(URL+"/functions/v1/server-api"))
            .header("Authorization", "Bearer " + anonKey)
            .header("X-SERVER-HEADER", adminKey)
            .header("X-Function", "verify-connection")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{}"))
            .build();

        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            
            if (response.statusCode() >= 400) {
                System.err.println("Cloud Error (" + response.statusCode() + "): " + response.body());
                return false;
            }
            
            // Connection Validated
            return true;
        } catch (Exception e) {
            System.err.println("Network/Parsing Error: " + e.getMessage());
            return false;
        }
    }

    public static Object callEdgeFunction(String func, String jsonData) {

        String anonKey = ConfigLoader.getAnonKey();

        final String BASE_URL = ConfigLoader.getProjectUrl()+"/functions/v1/server-api";
        final String SERVER_HEADER = ConfigLoader.config.getProperty("server.header");

        // Parse the json to List of records
        Gson gson = new Gson();
        Type listType = new TypeToken<List<Map<String, Object>>>(){}.getType();

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(BASE_URL))
            .header("Authorization", "Bearer " + anonKey)
            .header("X-SERVER-HEADER", SERVER_HEADER)
            .header("X-Function", func)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonData))
            .build();

        try {
            // Receive response after sending request
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            
            if (response.statusCode() >= 400) {
                System.err.println("Cloud Error (" + response.statusCode() + "): " + response.body());
                return null;
            }
            
            String body = response.body();
            // Parse the body into list
            if (body.trim().startsWith("[")) {
                return gson.fromJson(body, listType);
            } else {
                return gson.fromJson(body, Map.class);
            }
        } catch (Exception e) {
            System.err.println("Network/Parsing Error: " + e.getMessage());
            return null;
        }
    }
}

class CloudDataBaseInfo {

    /**
     * Attempts to verify the database connection using the provided credentials.
     * This method is purely for connection checking and returns the status.
     * It does NOT save the configuration or display dialogs.
     * * @return true if the connection is successful, false otherwise.
     */
    public static boolean verification(String cloudUrl, String cloudKey, String adminKey, Component parent) {
        
        // We send an empty request to see if the cloud responds
        try {
            boolean result = CloudAPI.verifyConnection(cloudUrl, cloudKey, adminKey);
            
            // If the function returns, the keys are valid
            if (result) {
                JOptionPane.showMessageDialog(
                    parent, 
                    "Cloud connection validated.\nSetting things up...", 
                    "Success", 
                    JOptionPane.INFORMATION_MESSAGE
                );
                return true;
            } else {
                throw new Exception("Invalid response from Cloud.");
            }
            
        } catch (Exception e) {
            JOptionPane.showMessageDialog(
                parent, 
                "Verification Failed.\nPlease check your URL, Anon Key, and Admin Key.", 
                "Error", 
                JOptionPane.ERROR_MESSAGE
            );
            return false;
        }
    }

    public static void fetchConfigurationFromCloud() {
        String localDbUrl = ConfigLoader.getLocalDBUrl();
        String confTable = ConfigLoader.config.getProperty("CONFIGURATION_TABLE");

        // Fetch data from cloud
        try {
            Object response = CloudAPI.callEdgeFunction("fetch-all-config", "{}");
            
            if (!(response instanceof List)) {
                System.err.println("Configuration Sync Failed: Invalid response or Cloud Unreachable.");
                return; 
            }

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> cloudData = (List<Map<String, Object>>) response;

            try (Connection localConn = DriverManager.getConnection(localDbUrl)) {
                localConn.setAutoCommit(false);

                // Clear local table
                try (Statement st = localConn.createStatement()) {
                    st.executeUpdate("DELETE FROM " + confTable);
                }

                // Insert (sync)
                String insertLocalSql = "INSERT INTO " + confTable + " (category, item_value) VALUES (?, ?)";
                try (PreparedStatement insertStmt = localConn.prepareStatement(insertLocalSql)) {
                    for (Map<String, Object> row : cloudData) {
                        String category = String.valueOf(row.get("category"));
                        String itemValue = String.valueOf(row.get("item_value"));
                        
                        insertStmt.setString(1, category);
                        insertStmt.setString(2, itemValue.toUpperCase());
                        insertStmt.addBatch();
                    }
                    
                    insertStmt.executeBatch();
                    localConn.commit();
                    System.out.println("✓ Synced " + cloudData.size() + " config items from Cloud.");
                }
            } catch (SQLException e) {
                System.err.println("Database Error during config sync: " + e.getMessage());
            }

            // Update memory cache so UI reflects changes immediately
            DataPlace.configMap = HelperFunctions.loadConfigMap(localDbUrl);

        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
        }
    }



    public static void createTables() {
        Object rawResponse = CloudAPI.callEdgeFunction("setup-db", "{}"); // get configTable row count
        OptionsManager.syncPendingConfigurations();

        //parse rawResponse to retrive count
        if (rawResponse instanceof Map) {
            
            @SuppressWarnings("unchecked")
            Map<String, Object> responseMap = (Map<String, Object>) rawResponse;
            
            int configRowCount = 0;  // default to 0 if something goes wrong
            if (responseMap.containsKey("configRowCount") && responseMap.get("configRowCount") != null) {
                // cast to Number first, then get the int value. 
                configRowCount = ((Number) responseMap.get("configRowCount")).intValue();
            }
            
            System.out.println("Cloud Config Table Row Count: " + configRowCount);
            
            if (configRowCount != 0) 
                HelperFunctions.performSyncWithProgress(
                    null, 
                    ()->fetchConfigurationFromCloud(), // sync cloud -> application
                    ()-> {}
                ); 
                
        } else {
            System.err.println("Setup check failed or returned unexpected format.");
        }
    }

}
