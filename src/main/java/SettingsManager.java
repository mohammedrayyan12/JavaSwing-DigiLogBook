import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.stream.Stream;

import java.awt.*;
import java.awt.event.MouseAdapter;

import javax.swing.*;

import java.awt.event.MouseEvent;

public class SettingsManager {
    
    private static String cloudUrl = ConfigLoader.config.getProperty("project.url");
	private static String cloudKey = ConfigLoader.config.getProperty("anon.key");
	private static String cloudAdminKeyValue = ConfigLoader.config.getProperty("server.header");

    private static JFrame jf;
	private static JButton settingsButton;
    private static JDialog settingsDialog;
    
	public static void configureSettings(JFrame jfP, JButton caller) {

        //parent component
        jf = jfP;

		settingsDialog = new JDialog(jf, "Settings", true);

		// caller 
		settingsButton = caller;

		System.out.println("Settings button clicked!");

		JTabbedPane ooptions = new JTabbedPane() {
			@Override
			public Dimension getPreferredSize() {
				Component selected = getSelectedComponent();
				if (selected != null) {
					Dimension d = selected.getPreferredSize();
					int tabHeaderHeight = getUI().getTabRunCount(this) * 32; // Approx header height
					
					// Calculate required size based on content + headers
					int reqWidth = d.width + 20; 
					int reqHeight = d.height + tabHeaderHeight;

					// Return the LARGER of (Required Size) vs (Minimum Size)
					return new Dimension(
						Math.max(reqWidth, 400), 
						Math.max(reqHeight, 180)
					);
				}
				return super.getPreferredSize();
			}
		};


		try {
			ooptions.addTab("Configuration Details", createConfigFolderPanel());
			ooptions.addTab("Auto Save/Delete", createAutoDeleteConfig());
			ooptions.addTab("Cloud Database", createCloudDBConfig());
		} catch (Exception e1) {
			System.err.println("ERROR: While Adding Tabs to Settings Dialog");
			e1.printStackTrace();
		}
		ooptions.addChangeListener(ee -> {
			settingsDialog.revalidate();
			settingsDialog.pack();
			settingsDialog.setLocationRelativeTo(jf);
		});
		
		// Add main panel to the center of the settings dialog
		settingsDialog.add(ooptions, BorderLayout.CENTER); 

		// Trigger ChangeListener for first time 
		ooptions.setSelectedIndex(1);
		ooptions.setSelectedIndex(0);

		Object target = settingsButton.getClientProperty("targetTab");
		if (target instanceof Integer) {
			ooptions.setSelectedIndex((Integer) target);
			// Clear the property so it doesn't open that tab every time thereafter
			settingsButton.putClientProperty("targetTab", null);
		}

		settingsDialog.setVisible(true);

    }

    private static JPanel createConfigFolderPanel() {
		JPanel mainPanel = new JPanel(new GridBagLayout());

		final Runnable[] refreshConfigurationFolder = new Runnable[1];

		// As Callable can only be called once, create a helper method (runnable) that can be called anytime to refresh the UI 
		refreshConfigurationFolder[0] = () -> {
			mainPanel.removeAll(); // Clear existing buttons
			GridBagConstraints gbc = new GridBagConstraints();
			gbc.insets = new Insets(5, 10, 5, 10);
			gbc.fill = GridBagConstraints.HORIZONTAL;
			gbc.gridx = 0;
			gbc.gridy = 0;

			// --- SECTION: Edit Options ---
			JLabel label = new JLabel("\u2699 Edit Application References");
			label.setFont(new Font("SansSerif", Font.BOLD, 14));
			mainPanel.add(label, gbc);

			// Refresh Button to sync cloud => application
			gbc.gridx++;
			JButton refresh = new JButton("\u27F3");

			refresh.addActionListener(ee -> {
				boolean isVerified = Boolean.parseBoolean(
					ConfigLoader.config.getProperty("CLOUD_DB_VERIFIED", "false")
				);

				if (isVerified) { 
					HelperFunctions.performSyncWithProgress(
						jf, 
						()->{ CloudDataBaseInfo.fetchConfigurationFromCloud(); }, 
						()->{}
					);
				} else {
					Object[] options = {"Verify","Maybe Later"};
					int choice = JOptionPane.showOptionDialog(
						jf, 
						"Cloud Database is not Configured or Verified.", 
						"Verification Required", 
						JOptionPane.OK_CANCEL_OPTION, 
						JOptionPane.WARNING_MESSAGE,
						null, 
						options, 
						options[0]
					);
					
					if (choice == JOptionPane.OK_OPTION) {
						settingsDialog.dispose();
						settingsButton.putClientProperty("targetTab", 2);
						settingsButton.doClick();
					}
				}
			});
					
			mainPanel.add(refresh);
			gbc.gridx--;
			//

			// Dynamic Options to manage
			gbc.gridy++;
			JButton manageCatsBtn = new JButton("+ Add / Remove Categories");
			manageCatsBtn.setFont(new Font("SansSerif", Font.ITALIC, 12));
			// This helper would handle adding/deleting keys from the config table
			manageCatsBtn.addActionListener(ee -> HelperFunctions.showCategoryManagerDialog(mainPanel,refreshConfigurationFolder[0]));
			mainPanel.add(manageCatsBtn, gbc);

			Set<String> categories = DataPlace.configMap.keySet(); 
			
			for (String cat : categories) {
				gbc.gridy++;
				JButton btn = new JButton("Manage " + cat);
				btn.addActionListener(ee -> HelperFunctions.showEditDialog(cat, mainPanel));
				mainPanel.add(btn, gbc);
			}

			// --- SECTION: Danger Zone ---
			gbc.gridy++;
			gbc.insets = new Insets(30, 10, 10, 10);
			JButton deleteConfigurations = new JButton("\uD83D\uDDD1 Delete Configuration");
			deleteConfigurations.setBackground(new Color(220, 53, 69)); 
			deleteConfigurations.setForeground(Color.WHITE); 
			deleteConfigurations.setFocusPainted(false);
			deleteConfigurations.setFont(new Font("SansSerif", Font.BOLD, 12));

			// Makes the background color visible on MacOS and some Windows themes
			deleteConfigurations.setContentAreaFilled(true);
			deleteConfigurations.setOpaque(true);
			deleteConfigurations.setBorderPainted(false);
			mainPanel.add(deleteConfigurations, gbc);

			deleteConfigurations.addActionListener(ee -> {
				// Checkbox for cloud deletion 
				JCheckBox deleteCloudCB = new JCheckBox("Wipe Cloud Database (Delete all tables)");
				deleteCloudCB.setForeground(java.awt.Color.RED);
				deleteCloudCB.setFocusPainted(false);

				// Layout 
				JPanel panel = new JPanel();
				panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
				
				panel.add(new JLabel("CRITICAL ACTION: This will delete local configurations."));
				panel.add(new JLabel("The application will terminate and must be re-configured."));
				panel.add(Box.createVerticalStrut(15));
				panel.add(deleteCloudCB);
				panel.add(Box.createVerticalStrut(5));
				panel.add(new JLabel("<html><i>Warning: Deleting the cloud is irreversible.</i></html>"));

				// Confirm Dialog
				int response = JOptionPane.showConfirmDialog(
					mainPanel, 
					panel, 
					"Confirm Critical Deletion", 
					JOptionPane.YES_NO_OPTION, 
					JOptionPane.WARNING_MESSAGE
				);

				// Deletion
				if (response == JOptionPane.YES_OPTION) {
					try {
						// Perform Local Cleanup 
						System.out.println("Deleting local data...");

						Path CONFIG_DIR_PATH = Paths.get(System.getProperty("user.home"), ".DigiLogBook");
						ConfigLoader.deleteConfigFolder(CONFIG_DIR_PATH);

						// Check if Cloud Wipe was requested
						if (deleteCloudCB.isSelected() && Boolean.parseBoolean(ConfigLoader.config.getProperty("CLOUD_DB_VERIFIED", "false"))) {
							System.out.println("Initiating Cloud Wipe...");
							CloudAPI.callEdgeFunction("teardown-db", "{}");
						}
						
						// Clear Prefs stored 
						ExpiringPrefs.deleteAppPrefs();

						JOptionPane.showMessageDialog(jf, "System reset successful. Terminating.");

						// Terminate the app
						System.out.println("Terminating Application...");
						
						System.exit(0);
						
					} catch (Exception ex) {
						JOptionPane.showMessageDialog(jf, "Error during cleanup: " + ex.getMessage());
						ex.printStackTrace();
					}
				}
			});
			
			mainPanel.revalidate();
			mainPanel.repaint();

			settingsDialog.pack();
		};

		refreshConfigurationFolder[0].run();
		return mainPanel;
	}

	private static JPanel createAutoDeleteConfig() {
		JPanel mainPanel = new JPanel();
		mainPanel.setLayout(new GridBagLayout());
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.insets = new Insets(5, 10, 5, 10); 
		gbc.fill = GridBagConstraints.HORIZONTAL; 
		int iX = 0, iY = 0; // for gbc 
		gbc.weightx = 1.0; 

		if (Boolean.parseBoolean(ConfigLoader.config.getProperty("testing.skip.delete", "false"))) {
			JLabel warningLabel = new JLabel("\u26A0 Testing Mode: Deletions are disabled");
			warningLabel.setForeground(Color.RED);
			warningLabel.setFont(new Font("Arial", Font.BOLD, 12));
			gbc.gridy = iY++;
			mainPanel.add(warningLabel, gbc);
		}

		boolean autoSavedState = Boolean.parseBoolean(ConfigLoader.config.getProperty("auto.save"));

		JToggleButton enableAutoSave =  new JToggleButton("Enable Auto Save"); enableAutoSave.setSelected(autoSavedState);


		// --- AutoSave Label ---
		JLabel autoSaveLabel = new JLabel("Auto Save Directory");
		gbc.gridx = iX;
		gbc.gridy = iY++;
		gbc.weighty = 0.0; 
		mainPanel.add(autoSaveLabel, gbc);

		// --- Path to save file ---
		JTextArea autoSaveDir = new JTextArea();
		autoSaveDir.setEditable(false);
		autoSaveDir.setLineWrap(true);
		autoSaveDir.setWrapStyleWord(true);
		autoSaveDir.setText(ConfigLoader.config.getProperty("auto.save.records.directory"));

		JScrollPane scrollPane = new JScrollPane(autoSaveDir);
		gbc.gridx = 0;
		gbc.gridy = iY++;
		gbc.weighty = 1.0; 
		mainPanel.add(scrollPane, gbc);

		//Mouse Listener to Set AutoSave Directory
		autoSaveDir.addMouseListener(new MouseAdapter() {
			public void mouseClicked(MouseEvent e) {
				if (!autoSaveDir.isEnabled()) return;

				System.out.println("Text Area Clicked");

				JFileChooser fileChooser = new JFileChooser();

				// Configure the file chooser to select directories only
				fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
				
				// Set a default starting directory as current working directory
				fileChooser.setCurrentDirectory(new File(ConfigLoader.config.getProperty("auto.save.records.directory")));

				int result = fileChooser.showSaveDialog(autoSaveDir);

				if (result == JFileChooser.APPROVE_OPTION) {
					File selectedDirectory = fileChooser.getSelectedFile();
					String absolutePath = selectedDirectory.getAbsolutePath();
					
					String oldPathString = ConfigLoader.config.getProperty("auto.save.records.directory");

					Path oldPath = Paths.get(oldPathString);
					Path newPathDir = Paths.get(absolutePath);

					if (! (oldPath.equals(newPathDir) || !Files.isDirectory(oldPath)) ) {
						try {
							// Iterate through all files in the old directory
							try (Stream<Path> files = Files.list(oldPath)) {
								files.forEach(source -> {

									// Construct the destination path
									Path destination = newPathDir.resolve(source.getFileName());

									try {
										// Move the file. ATOMIC_MOVE ensures the file is moved in one operation, 
										// and REPLACE_EXISTING prevents errors if a file with the same name exists.
										Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

									} catch (IOException ee) {
										// Handle failure for individual file move (e.g., permission denied)
										System.err.println("Failed to move file " + source.getFileName() + ": " + ee.getMessage());

									}
								});
							}
							//delete the previous directory
							Files.delete(oldPath); 
							System.out.println("Previous autoSave directory");

						} catch (IOException ee) {
							// Handle critical errors like inability to create the new directory or list files
							System.err.println("Critical error during directory transfer: " + ee.getMessage());
						}
					}

					ConfigLoader.setAutoSaveDirectory(absolutePath);
					autoSaveDir.setText(absolutePath);

					JOptionPane.showMessageDialog(
						settingsDialog, 
						"AutoSave directory set to: \n" + absolutePath + "\n(Exported and deleted deleted file in: " + oldPathString + " )", 
						"Location Selected", 
						JOptionPane.INFORMATION_MESSAGE);	
				} else if (result == JFileChooser.CANCEL_OPTION) {
					// User cancelled the dialog
					System.out.println("Folder selection cancelled by user.");
				}
				settingsDialog.pack();
			}
		});
		

		// --- Recent Cleanup ---
		JLabel cleanUpL = new JLabel("Recent Cleanup (Local DB): " + ConfigLoader.config.getProperty("local.auto.delete.last.run.date"));  
		gbc.gridy = iY++; mainPanel.add(cleanUpL,gbc);

		JLabel cleanUpC = new JLabel("Recent Cleanup (Cloud DB): " + ConfigLoader.config.getProperty("cloud.auto.delete.last.run.date"));  
		gbc.gridy = iY++; mainPanel.add(cleanUpC,gbc);

		// --- Time Duration to delete (Local) ---
		JPanel timeDuration = new JPanel(new GridLayout(2, 2));
		JLabel timeDurationLocalLabel = new JLabel("Duration of cleanup (Local DB):  "); timeDuration.add(timeDurationLocalLabel); 

		JComboBox timeDurationLocal = new JComboBox<>(new String[] {"1 Month", "3 Months", "6 Months", "9 Months", "12 Months"}); timeDuration.add(timeDurationLocal);

		// --- Time Duration to delete (Cloud) ---
		JLabel timeDurationCloudLabel = new JLabel("Duration of cleanup (Cloud DB):  "); timeDuration.add(timeDurationCloudLabel); 

		JComboBox timeDurationCloud = new JComboBox<>(new String[] {"1 Week", "2 Weeks", "3 Weeks", "4 Weeks"}); timeDuration.add(timeDurationCloud);


		gbc.gridy = iY++; mainPanel.add(timeDuration,gbc);

		gbc.gridy = iY++; mainPanel.add(enableAutoSave,gbc);
		enableAutoSave.addActionListener(ee -> {
			boolean enabled = enableAutoSave.isSelected();
			String text =  (enabled) ?  "Disable Auto Save" : "Enable Auto Save";
			enableAutoSave.setText(text);
			timeDurationCloud.setEnabled(enabled);
			timeDurationLocal.setEnabled(enabled);
			cleanUpC.setVisible(enabled);
			cleanUpL.setVisible(enabled);
			autoSaveDir.setEnabled(enabled);

			//save updated property
			ConfigLoader.setAutoSaveFeature("auto.save", String.valueOf(enabled));
			if (enabled) {
				String AUTOSAVE_DIR_PATH = ConfigLoader.config.getProperty("auto.save.records.directory");
				if (AUTOSAVE_DIR_PATH.equals("autoSaved_Session_Records"))
					AUTOSAVE_DIR_PATH = Paths.get(System.getProperty("user.home"), "autoSaved_Session_Records").toString();
				if (!Paths.get(AUTOSAVE_DIR_PATH).toFile().getAbsoluteFile().exists()) {
					Paths.get(AUTOSAVE_DIR_PATH).toFile().getAbsoluteFile().mkdirs();
				}
				ConfigLoader.setAutoSaveDirectory(AUTOSAVE_DIR_PATH);
			} else {
				String AUTOSAVE_DIR_PATH = ConfigLoader.config.getProperty("auto.save.records.directory");
				if (AUTOSAVE_DIR_PATH.equals("autoSaved_Session_Records"))
					AUTOSAVE_DIR_PATH = Paths.get(System.getProperty("user.home"), "autoSaved_Session_Records").toString();
				if (Paths.get(AUTOSAVE_DIR_PATH).toFile().getAbsoluteFile().exists()) {
					Paths.get(AUTOSAVE_DIR_PATH).toFile().getAbsoluteFile().delete();
				}
			}
			autoSaveDir.setText(!enabled ? "(Auto Save Disabled)" : ConfigLoader.config.getProperty("auto.save.records.directory")); 

			settingsDialog.pack();

		});
		
		boolean enabled = enableAutoSave.isSelected();
		
		if (enabled) {
			String AUTOSAVE_DIR_PATH = ConfigLoader.config.getProperty("auto.save.records.directory");
			if (AUTOSAVE_DIR_PATH.equals("autoSaved_Session_Records"))
				AUTOSAVE_DIR_PATH = Paths.get(System.getProperty("user.home"), "autoSaved_Session_Records").toString();
			if (!Paths.get(AUTOSAVE_DIR_PATH).toFile().getParentFile().exists()) {
				Paths.get(AUTOSAVE_DIR_PATH).toFile().getParentFile().mkdirs();
			}
			ConfigLoader.setAutoSaveDirectory(AUTOSAVE_DIR_PATH);
		} else {
			String AUTOSAVE_DIR_PATH = ConfigLoader.config.getProperty("auto.save.records.directory");
			if (AUTOSAVE_DIR_PATH.equals("autoSaved_Session_Records"))
				AUTOSAVE_DIR_PATH = Paths.get(System.getProperty("user.home"), "autoSaved_Session_Records").toString();
			if (Paths.get(AUTOSAVE_DIR_PATH).toFile().getAbsoluteFile().exists()) {
				Paths.get(AUTOSAVE_DIR_PATH).toFile().getAbsoluteFile().delete();
			}
		}

		String text = (enabled) ? "Disable Auto Save" : "Enable Auto Save";
		enableAutoSave.setText(text);
		
		// Explicitly set the state of dependent components
		timeDurationCloud.setEnabled(enabled);
		timeDurationLocal.setEnabled(enabled);
		cleanUpC.setVisible(enabled);
		cleanUpL.setVisible(enabled);
		
		// Update the directory field
		autoSaveDir.setText(!enabled ? "(Auto Save Disabled)" : ConfigLoader.config.getProperty("auto.save.records.directory")); 
		autoSaveDir.setEnabled(enabled);

		// Calculate index to set 
		timeDurationLocal.setSelectedIndex(Integer.parseInt(ConfigLoader.config.getProperty("local.auto.delete.duration")) / 3);
		timeDurationCloud.setSelectedIndex(Integer.parseInt(ConfigLoader.config.getProperty("cloud.auto.delete.duration")) - 1);

		//Action Listeners
		timeDurationLocal.addActionListener(ee -> {
			String selectedDuration = (String) timeDurationLocal.getSelectedItem();

			String[] parts = selectedDuration.split(" ");
			int duration = Integer.parseInt(parts[0]);

			ConfigLoader.setAutoDeleteDuration("local.auto.delete.duration", String.valueOf(duration));
			System.out.println("(LOCAL DB) Auto Delete Duration set to: " + duration);
		});

		timeDurationCloud.addActionListener(ee -> {
			String selectedDuration = (String) timeDurationCloud.getSelectedItem();

			String[] parts = selectedDuration.split(" ");
			int duration = Integer.parseInt(parts[0]);
			
			ConfigLoader.setAutoDeleteDuration("cloud.auto.delete.duration", String.valueOf(duration));
			System.out.println("(CLOUD DB) Auto Delete Duration set to: " + duration);
		});
		return mainPanel;
	}

	private static JPanel createCloudDBConfig() {
		// main panel with padding
		JPanel mainPanel = new JPanel(new GridBagLayout());
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.anchor = GridBagConstraints.WEST;
		gbc.insets = new Insets(5, 10, 5, 10); // padding
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.weightx = 1.0;

		JLabel cloudDatabaseLabel = new JLabel("Cloud Database Configuration");
		JLabel cloudProjectURL = new JLabel("Project URL:"); cloudProjectURL.setVisible(false);
		JLabel cloudProjectKey = new JLabel("Publishable/Anon Key:"); cloudProjectKey.setVisible(false);
		JLabel cloudAdminKey = new JLabel("Admin Key:"); cloudAdminKey.setVisible(false);

		gbc.gridx = 0;
		gbc.gridy = 0;
		mainPanel.add(cloudDatabaseLabel, gbc);


		JPanel sensitivePanel = new JPanel(new GridBagLayout());
		GridBagConstraints gbcs = new GridBagConstraints();
		gbcs.anchor = GridBagConstraints.WEST;
		gbcs.fill = GridBagConstraints.HORIZONTAL;
		gbcs.weightx = 1.0;

		boolean isVerified = Boolean.parseBoolean(ConfigLoader.config.getProperty("CLOUD_DB_VERIFIED", "false"));
		JLabel verifiedorNot = (isVerified) ? new JLabel("Verfied"): new JLabel("<html>Verification Failed<br>Re-configure application with right credentials</html>");
		verifiedorNot.setFont(new Font("Arial", Font.BOLD, 14));
		if (isVerified) verifiedorNot.setForeground(new Color(52, 199, 89)); // Green
		else verifiedorNot.setForeground(Color.RED);

		if (isVerified) {
			JTextField cloudUrlField = new JTextField(cloudUrl, 25);
			cloudUrlField.setEditable(false);
			JTextField cloudKeyField = new JTextField(cloudKey,25); cloudKeyField.setVisible(false);

			int iX = 0, iY=0;
			gbcs.gridx = iX; 
			gbcs.gridy=iY++; sensitivePanel.add(cloudProjectURL,gbcs);
			gbcs.gridy=iY++; sensitivePanel.add(cloudUrlField,gbcs);
			gbcs.gridy=iY++; sensitivePanel.add(cloudProjectKey,gbcs);
			gbcs.gridy = iY++; sensitivePanel.add(cloudKeyField,gbcs); 

		} else {
			verifiedorNot.setVisible(false);
			JButton addCloudDatabaseButton = new JButton("Add Cloud Database Info");
			addCloudDatabaseButton.addActionListener(ee -> {
				// --- Inner Dialog (Add Info) ---
				JDialog addInfoDialog = new JDialog(jf, "Add Cloud Database Info", true);
				addInfoDialog.setSize(350, 300);
				addInfoDialog.setLocationRelativeTo(settingsDialog); 
				addInfoDialog.setLayout(new GridBagLayout());
				
				GridBagConstraints innerGbc = new GridBagConstraints();
				innerGbc.fill = GridBagConstraints.HORIZONTAL;
				innerGbc.insets = new Insets(5, 10, 5, 10);
				innerGbc.weightx = 1.0;

				JTextField cloudUrlField = new JTextField(20);
				JTextField cloudKeyField = new JTextField(20);
				JPasswordField cloudAdminKeyField = new JPasswordField(20);
				JButton saveButton = new JButton("Verify and Save");

				innerGbc.gridx = 0; innerGbc.gridy = 0; addInfoDialog.add(new JLabel("<html>Enter Project URL<font color='red'>*</font></html>"), innerGbc);
				innerGbc.gridy++; addInfoDialog.add(cloudUrlField, innerGbc);                
				innerGbc.gridy++; addInfoDialog.add(new JLabel("<html>Enter Publishable/Anon Key<font color='red'>*</font></html>"), innerGbc);
				innerGbc.gridy++; addInfoDialog.add(cloudKeyField, innerGbc);
				innerGbc.gridy++; addInfoDialog.add(new JLabel("<html>Enter Admin Key<font color='red'>*</font></html>"),innerGbc);
				innerGbc.gridy++; addInfoDialog.add(cloudAdminKeyField, innerGbc);
				innerGbc.gridy++; addInfoDialog.add(saveButton, innerGbc);
				
				cloudUrlField.addActionListener(k -> {
					cloudKeyField.requestFocusInWindow();
				});

				cloudKeyField.addActionListener(k -> {
					cloudAdminKeyField.requestFocusInWindow();
				});

				cloudAdminKeyField.addActionListener(k -> {
					saveButton.doClick();
				});

				saveButton.addActionListener(eee -> {

					cloudUrl = cloudUrlField.getText().trim();
					cloudKey = cloudKeyField.getText().trim();
					cloudAdminKeyValue = new String(cloudAdminKeyField.getPassword()).trim();

					if (cloudUrl.isEmpty() || cloudKey.isEmpty() || cloudAdminKeyValue.isEmpty() ) {
						JOptionPane.showMessageDialog(addInfoDialog, "Cannot be blank.", "Invalid Input", JOptionPane.ERROR_MESSAGE);
						return;
					}

					boolean verification = CloudDataBaseInfo.verification(cloudUrl,cloudKey, cloudAdminKeyValue, settingsDialog);

					if(!verification) {
						verifiedorNot.setText("<html>Verification Failed<br>Re-configure application with right credentials</html>");
						verifiedorNot.setForeground(Color.RED); 
					} else {
						// 
						verifiedorNot.setText("Verifying & Setting up Cloud...");
						verifiedorNot.setForeground(Color.ORANGE);
						// Background task
						new Thread(() -> {
							try {
								CloudDataBaseInfo.createTables();

								SwingUtilities.invokeLater(() -> {
									verifiedorNot.setText("Verified"); // Change verified status
									verifiedorNot.setForeground(new Color(52, 199, 89)); // Green
								});
							} catch (Exception ex) {
								// If it fails, pop an error back on the UI thread
								SwingUtilities.invokeLater(() -> {
									verifiedorNot.setText("Verification Failed"); // Change verified status
									verifiedorNot.setForeground(new Color(52, 199, 89)); // Green
								});

								HelperFunctions.showSyncStatusDialog(
									jf,
									"Cloud table creation failed. Try again!", 
									JOptionPane.ERROR_MESSAGE
								);
								ex.printStackTrace();
							} finally {
								String text = verifiedorNot.getText();
								boolean success = ( (text != null) && "Verified".equals(text.trim()) );
								if (success) { 
									ConfigLoader.saveCloudDbConfig(cloudUrl, cloudKey, cloudAdminKeyValue, success);
								}
							}
						}).start();
					
					}

					addInfoDialog.dispose();
					settingsDialog.dispose();
					settingsButton.putClientProperty("targetTab", 2);
					settingsButton.doClick(); // to repaint Settings Dialog
				});

				addInfoDialog.setVisible(true);
			});
			sensitivePanel.add(addCloudDatabaseButton);
		}

		gbc.gridy = 1; // Put sensitive panel on the next row visually
		mainPanel.add(sensitivePanel, gbc);

		gbc.gridy = 2;
		gbc.anchor = GridBagConstraints.CENTER;   // Center the component within its cell
		gbc.fill = GridBagConstraints.NONE; 
		mainPanel.add(verifiedorNot,gbc); 

		return mainPanel;
	}
}
