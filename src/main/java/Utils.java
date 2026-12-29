
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.List;
import java.util.Map;

import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import javax.swing.*;


class HelperFunctions {

    /**
     * ASCII digit runs compare as integers, so large values never overflow.
     * Every other character compares alphabetically, ignoring case.
     * Extra leading zeros break ties only when the two values are otherwise equal.
     */
    public static final Comparator<String> NATURAL_ORDER = HelperFunctions::compareNatural;

    public static int compareNatural(String a, String b) {
        if (a == b) return 0;
        if (a == null) return -1;
        if (b == null) return 1;

        int i = 0;
        int j = 0;
        int zeroBias = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (ca >= '0' && ca <= '9' && cb >= '0' && cb <= '9') {
                int startA = i;
                int startB = j;
                while (i < a.length() && a.charAt(i) == '0') i++;
                while (j < b.length() && b.charAt(j) == '0') j++;
                int sigA = i;
                int sigB = j;
                while (i < a.length() && a.charAt(i) >= '0' && a.charAt(i) <= '9') i++;
                while (j < b.length() && b.charAt(j) >= '0' && b.charAt(j) <= '9') j++;
                int cmp = Integer.compare(i - sigA, j - sigB);
                if (cmp == 0) {
                    cmp = a.substring(sigA, i).compareTo(b.substring(sigB, j));
                }
                if (cmp != 0) return cmp;
                if (zeroBias == 0) {
                    zeroBias = Integer.compare(i - startA, j - startB);
                }
            } else {
                int cmp = Character.compare(Character.toUpperCase(ca), Character.toUpperCase(cb));
                if (cmp != 0) return cmp;
                i++;
                j++;
            }
        }
        int tail = Integer.compare(a.length() - i, b.length() - j);
        return tail != 0 ? tail : zeroBias;
    }

    public static Map<String, List<String>> loadConfigMap(String JDBC_URL_local) {
		Map<String, List<String>> map = new LinkedHashMap<>(); // preserves the order of categories
		String confTable = ConfigLoader.config.getProperty("CONFIGURATION_TABLE");
		
		try (Connection conn = DriverManager.getConnection(JDBC_URL_local);
			Statement stmt = conn.createStatement();
			ResultSet rs = stmt.executeQuery("SELECT category, item_value FROM " + confTable + " ORDER BY category, item_value")) {

			while (rs.next()) {
				String category = rs.getString("category");
				String value = rs.getString("item_value");
				
				// If it's a new category, initialize the list with the category name as the first item (Header)
				map.computeIfAbsent(category, k -> {
					List<String> list = new ArrayList<>();
					list.add(k);
					return list;
				}).add(value);
			}
		} catch (SQLException e) {
			System.err.println("Error loading configMap from local DB");
			e.printStackTrace();
		}
		for (List<String> items : map.values()) {
			if (items.size() > 1) {
				items.subList(1, items.size()).sort(NATURAL_ORDER);
			}
		}
        map.put("Subject", getCleanSubjects(map));
		return map;
	}

    public static List<String> getCleanSubjects(Map<String, List<String>> map) {
        List<String> unSubjects = map.getOrDefault("Subject", new ArrayList<>());
        List<String> cleanSubs = new ArrayList<>();

        for (String sub: unSubjects) {
            String cleanSub = sub;
            if (sub.contains("{") && sub.endsWith("}")) {  // { } reserved for depts in subjects
                int i = sub.indexOf("{");
                cleanSub = sub.substring(0, i).trim();
            }
            cleanSubs.add(cleanSub);
        }
        
        return cleanSubs;
    } 

    public static void performSyncWithProgress(Window parent, Runnable syncTask, Runnable onComplete) {
        JDialog syncDialog = new JDialog(parent, "Data Sync", Dialog.ModalityType.APPLICATION_MODAL);
        syncDialog.setUndecorated(true);
        
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createLineBorder(Color.GRAY, 2));
        
        JLabel label = new JLabel("\u27F3 Syncing with Cloud... Please wait.", JLabel.CENTER);
        JProgressBar progressBar = new JProgressBar();
        progressBar.setIndeterminate(true); // Spinning effect
        
        panel.add(label, BorderLayout.NORTH);
        panel.add(progressBar, BorderLayout.CENTER);
        panel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        
        syncDialog.add(panel);
        syncDialog.pack();
        syncDialog.setLocationRelativeTo(parent);

        // Start the background thread
        new Thread(() -> {
            try {
                syncTask.run();  
            } finally {
                SwingUtilities.invokeLater(() -> {
                    syncDialog.dispose();
                    onComplete.run(); // when background thread finishes 
                });
            }
        }).start();

        // Show the dialog until background thread is running to avoid user interaction 
        syncDialog.setVisible(true);
    }

    public static void showSyncStatusDialog(Component parent, String message, int messageType) {
        SwingUtilities.invokeLater(() -> {
            JOptionPane.showMessageDialog(
                parent, 
                message, 
                "Sync Status", 
                messageType
            );
        });
    }

    public static Map<String, String> getCurrentFilters() {
        Map<String, String> filters = new HashMap<>();
        for (JComboBox<String> combo : DataPlace.dynamicCombos) {
            String category = combo.getName(); 
            String selected = combo.getSelectedItem().toString().trim();
            filters.put(category, selected);
        }
        return filters;
    }
    
    public static Map<String, String> parseJsonToMap(String json) {
        Map<String, String> map = new HashMap<>();
        if (json == null || json.isEmpty() || json.equals("{}")) return map;

        // Remove curly braces and split by ","
        String clean = json.substring(1, json.length() - 1);
        String[] pairs = clean.split(",");

        for (String pair : pairs) {
            String[] keyValue = pair.split(":");
            if (keyValue.length == 2) {
                // Strip quotes and whitespace
                String key = keyValue[0].replaceAll("\"", "").trim();
                String value = keyValue[1].replaceAll("\"", "").trim();
                map.put(key, value);
            }
        }
        return map;
    }

    public static void showCategoryManagerDialog(JPanel parent, Runnable onRefresh) {
        Window parentWindow = SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(parentWindow, "Manage Categories", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setLayout(new BorderLayout());

        // 1. Get current categories from the keys of your memory map
        List<String> categories = new ArrayList<>(DataPlace.configMap.keySet());
        final boolean[] dataChanged = {false};

        JPanel listPanel = new JPanel();
        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        listPanel.setBackground(Color.WHITE);

        // Initial render of categories
        renderCategoryRows(listPanel, categories, dataChanged);

        // 2. Footer for adding a New Category
        JPanel footer = new JPanel(new BorderLayout(5, 5));
        footer.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        
        JTextField inputField = new JTextField();
        inputField.setBorder(BorderFactory.createTitledBorder("New Category Name"));
        JButton addBtn = new JButton("+ Create");

        addBtn.addActionListener(e -> {
            String newCat = inputField.getText().trim();
            if (!newCat.isEmpty() && !categories.contains(newCat)) {
                // Initialize in DB with an empty list so it exists as a key
                categories.add(newCat);
                dataChanged[0] = true;
                inputField.setText("");
                renderCategoryRows(listPanel, categories, dataChanged);
                new Thread(() -> {
                    OptionsManager.saveCategoryItems(newCat, new HashSet<>(List.of("")), new HashSet<>());
                }).start();
            }
        });

        inputField.addActionListener(e -> {
            addBtn.doClick();
        });

        footer.add(inputField, BorderLayout.CENTER);
        footer.add(addBtn, BorderLayout.EAST);

        dialog.add(new JScrollPane(listPanel), BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);

        // 3. Update UI on close if changed
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (dataChanged[0]) {
                    onRefresh.run(); // Call the UI update trigger
                }
                dialog.dispose();
            }
        });

        dialog.setSize(350, 450);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    private static void renderCategoryRows(JPanel panel, List<String> categories, boolean[] dataChanged) {
        panel.removeAll();
        for (String cat : categories) {
            JPanel row = new JPanel(new BorderLayout());
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45));
            row.setBackground(Color.WHITE);
            row.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Color.LIGHT_GRAY));

            JLabel nameLabel = new JLabel("  " + cat);
            nameLabel.setFont(new Font("SansSerif", Font.PLAIN, 14));

            JButton delBtn = new JButton("\uD83D\uDDD1"); // Trash bin icon
            delBtn.setForeground(Color.RED);
            delBtn.setContentAreaFilled(false);
            delBtn.setBorderPainted(false);

            delBtn.addActionListener(e -> {
                int confirm = JOptionPane.showConfirmDialog(panel, 
                    "Delete '" + cat + "' and all its items?", "Confirm Delete", JOptionPane.YES_NO_OPTION);
                if (confirm == JOptionPane.YES_OPTION) {
                    OptionsManager.saveCategoryItems(cat,new HashSet<>(),
                    new HashSet<>(DataPlace.configMap.get(cat)));
                    categories.remove(cat);
                    dataChanged[0] = true;
                    renderCategoryRows(panel, categories, dataChanged);
                }
            });

            row.add(nameLabel, BorderLayout.CENTER);
            row.add(delBtn, BorderLayout.EAST);
            panel.add(row);
        }
        panel.revalidate();
        panel.repaint();
    }

    public static void addItemtoConfigurationUI(JPanel listPanel, String val,String filter, boolean[] isChanged, 
        List<String> localItems,Set<String> itemsToAdd,Set<String> itemsToDelete) {

        // Add element to UI
        JPanel row = new JPanel(new BorderLayout());
        row.setBackground(Color.WHITE);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        row.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Color.LIGHT_GRAY));

        JLabel label = new JLabel(val);
        label.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        JTextField editField = new JTextField(label.getText()); // For editing
        boolean matches = label.getText().trim().toLowerCase().contains(filter.toLowerCase()); // to match filter while adding 
        
        JButton removeBtn = new JButton("\uD83D\uDDD1"); // Trash can icon
        removeBtn.setForeground(Color.RED);
        removeBtn.setBorderPainted(false);
        removeBtn.setContentAreaFilled(false);

        JButton editBtn = new JButton("\u270E"); // Edit icon
        editBtn.setForeground(Color.BLACK);
        Color defaultC = editBtn.getBackground();
        // editBtn.setBorderPainted(false);
        // editBtn.setContentAreaFilled(false);

        Runnable exitEditMode = () -> {
            editBtn.setText("\u270E");  // edit icon
            editBtn.setBackground(defaultC);
            removeBtn.setText("\uD83D\uDDD1"); // trash can

            row.remove(editField);
            row.add(label, BorderLayout.CENTER);
            row.revalidate();
            row.repaint();
        };

        removeBtn.addActionListener(ee -> {
            // Cancel edit mode
            if ("\u2718".equals(removeBtn.getText())) {
                exitEditMode.run();
                return;
            }

            // Delete item (use current label text if previously edited)
            String currentVal = label.getText().trim();
            localItems.remove(currentVal);

            if (!itemsToAdd.remove(currentVal)) {
                itemsToDelete.add(currentVal);
            }

            isChanged[0] = true; // Mark as changed

            listPanel.remove(row);
            listPanel.revalidate();
            listPanel.repaint();
        });

        editBtn.addActionListener(ee -> {
            String icon = editBtn.getText();

            // Edit mode
            if ("\u270E".equals(icon)) {
                editBtn.setText("\u2714"); // tick mark
                editBtn.setBackground(Color.GREEN);
                removeBtn.setText("\u2718"); // "X"

                editField.setText(label.getText().trim());
                row.remove(label);
                row.add(editField, BorderLayout.CENTER);
                row.revalidate();
                row.repaint();

                editField.requestFocusInWindow();
                editField.selectAll();
            }
            // Save and exit edit mode
            else if ("\u2714".equals(icon)) {
                String updated = editField.getText().trim().toUpperCase();

                if (!updated.isEmpty()) {
                    String preVal = label.getText().trim();

                    if (!preVal.equals(updated)) {
                        label.setText(updated);

                        // Remove previous val
                        if (!itemsToAdd.remove(preVal)) {
                            itemsToDelete.add(preVal);
                        }
                        // and add updated val
                        itemsToAdd.add(updated);

                        isChanged[0] = true; 
                    }
                }
                exitEditMode.run();
            }
        });

        // Save on Enter key
        editField.addActionListener(e -> {
            if ("\u2714".equals(editBtn.getText())) {
                editBtn.doClick();
            }
        });
            

        JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actionsPanel.setOpaque(false); // inherit row's white background
        actionsPanel.add(editBtn);
        actionsPanel.add(removeBtn);
        

        row.add(label, BorderLayout.CENTER);
        row.add(actionsPanel, BorderLayout.EAST);
        row.setVisible(matches); // set visibility to current filter

        listPanel.add(row);
        listPanel.revalidate();
        listPanel.repaint();
    }

    public static void showEditDialog(String category, JPanel parent) {
		Window parentWindow = SwingUtilities.getWindowAncestor(parent);
		JDialog dialog = new JDialog(parentWindow, "Edit " + category, Dialog.ModalityType.APPLICATION_MODAL);
		dialog.setLayout(new BorderLayout());

        // Keep track of added and deleted items 
        Set<String> itemsToAdd = new HashSet<>();
        Set<String> itemsToDelete = new HashSet<>();

		List<String> localItems = OptionsManager.getCategoryItems(category);
		final boolean[] isChanged = {false}; // variables accessed inside lambdas or inner classes must be effectively final, hence create an array and change

		// Search Bar 
		JTextField searchField = new JTextField();
		searchField.setBorder(BorderFactory.createTitledBorder("Search " + category));
		
		JPanel listPanel = new JPanel();
		listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
		listPanel.setBackground(Color.WHITE);

		searchField.getDocument().addDocumentListener(new DocumentListener() {
			public void insertUpdate(DocumentEvent e) { updateListUI(listPanel, localItems, searchField.getText(), isChanged, false, itemsToAdd, itemsToDelete); }
			public void removeUpdate(DocumentEvent e) { updateListUI(listPanel, localItems, searchField.getText(), isChanged, false, itemsToAdd, itemsToDelete); }
			public void changedUpdate(DocumentEvent e) { updateListUI(listPanel, localItems, searchField.getText(), isChanged, false, itemsToAdd, itemsToDelete); }
		});


		JScrollPane scrollPane = new JScrollPane(listPanel);
		scrollPane.getViewport().setBackground(Color.WHITE);
		scrollPane.setBorder(BorderFactory.createEmptyBorder());

		// Footer (Input + Save Button)
		JPanel footer = new JPanel(new BorderLayout(5, 5));
		footer.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		
		JTextField inputField = new JTextField();
		JButton addBtn = new JButton("+ Add");
		JButton saveBtn = new JButton("Save & Close");
		saveBtn.setBackground(new Color(40, 167, 69)); // Green
		saveBtn.setForeground(Color.WHITE);
		saveBtn.setOpaque(true);
		saveBtn.setBorderPainted(false);

		addBtn.addActionListener(e -> {
			String val = inputField.getText().trim().toUpperCase();
			if (!val.isEmpty() && !localItems.contains(val)) {
				localItems.add(val);

                boolean wasJustRemoved = itemsToDelete.remove(val);
                if (!wasJustRemoved) {
                    itemsToAdd.add(val);
                }

				isChanged[0] = true;
				inputField.setText("");

                addItemtoConfigurationUI(listPanel, val, searchField.getText(), isChanged, localItems,itemsToAdd, itemsToDelete);
                
			}
		});

		saveBtn.addActionListener(e -> {
            if (!itemsToAdd.isEmpty() || !itemsToDelete.isEmpty()) {
                // Update locally and cloud
                OptionsManager.saveCategoryItems(category, itemsToAdd, itemsToDelete);
        
                isChanged[0] = false;
            }
			dialog.dispose();
		});

        inputField.addActionListener(e -> {
            addBtn.doClick();
        });

		JPanel inputRow = new JPanel(new BorderLayout(5, 0));
		inputRow.add(inputField, BorderLayout.CENTER);
		inputRow.add(addBtn, BorderLayout.EAST);

		footer.add(inputRow, BorderLayout.NORTH);
		footer.add(saveBtn, BorderLayout.SOUTH);

		// Safety Net: Window Listener
		dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
		dialog.addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				if (isChanged[0]) {
					int choice = JOptionPane.showConfirmDialog(dialog, 
						"You have unsaved changes. Save before closing?", "Unsaved Changes", 
						JOptionPane.YES_NO_CANCEL_OPTION);
					
					if (choice == JOptionPane.YES_OPTION) {
						if (!itemsToAdd.isEmpty() || !itemsToDelete.isEmpty()) {
                            // Update locally and cloud
                            OptionsManager.saveCategoryItems(category, itemsToAdd, itemsToDelete);
                            
                            isChanged[0] = false;
                        }
						dialog.dispose();
					} else if (choice == JOptionPane.NO_OPTION) {
						dialog.dispose();
					}
				} else dialog.dispose();
			}
		});

		// Final Assembly
		dialog.add(searchField, BorderLayout.NORTH);
		dialog.add(scrollPane, BorderLayout.CENTER);
		dialog.add(footer, BorderLayout.SOUTH);
		
		updateListUI(listPanel, localItems, "", isChanged, true, itemsToAdd, itemsToDelete); // Initial render
		
		dialog.setSize(350, 500);
		dialog.setLocationRelativeTo(parent);
		dialog.setVisible(true);
	}

    public static void updateListUI(JPanel listPanel, List<String> localItems, String filter, boolean[] isChanged, 
        boolean initialRender, Set<String> itemsToAdd, Set<String> itemsToDelete) {
    if (initialRender) {
        listPanel.removeAll();
        for (String item : localItems) {
            addItemtoConfigurationUI(listPanel, item,filter,isChanged,localItems, itemsToAdd, itemsToDelete);
        }
    } else {
        String lowerFilter = filter.toLowerCase();
        for (Component comp : listPanel.getComponents()) {
            if (comp instanceof JPanel row) {
                JLabel label = (JLabel) row.getComponent(0); //get Label to get text
                boolean matches = label.getText().trim().toLowerCase().contains(lowerFilter);
                row.setVisible(matches); // set visibility depending on filters match
            }
        }
    }
    listPanel.revalidate();
    listPanel.repaint();
}

    public static void styleLinkButton(JButton button, Color normalFg, Color hoverFg) {
        button.setFont(new Font("Arial", Font.BOLD, 18));
        button.setForeground(normalFg);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setFont(button.getFont().deriveFont(12f));

        button.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                button.setForeground(hoverFg);
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                button.setForeground(normalFg);
            }
        });
    }
}


// Calendar
class DatePicker {
    private JDialog dialog;
    private Calendar currentCalendar = new GregorianCalendar();
    private JLabel monthLabel;
    private JLabel yearLabel;
    private String day = "";
    private JButton[] dayButtons = new JButton[42];
    private String selectedDate;
    private JTextField targetTextField;

    public DatePicker(JFrame parent, JTextField targetTextField) {
        this.targetTextField = targetTextField;
        dialog = new JDialog(parent, "Select Date", true);
        dialog.setResizable(false);
        dialog.setSize(400, 280);
        dialog.setLocationRelativeTo(parent);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(createControlPanel(), BorderLayout.NORTH);
        panel.add(createCalendarPanel(), BorderLayout.CENTER);
        dialog.getContentPane().add(panel);
    }

    private JPanel createControlPanel() {
        JPanel panel = new JPanel(new BorderLayout());

        JPanel monthYearPanel = new JPanel(new FlowLayout());
        monthLabel = new JLabel("", JLabel.CENTER);
        monthLabel.setFont(new Font("SansSerif", Font.BOLD, 14));
        monthLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                showDropdownSelection("month");
            }
        });

        yearLabel = new JLabel("", JLabel.CENTER);
        yearLabel.setFont(new Font("SansSerif", Font.BOLD, 14));
        yearLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                showDropdownSelection("year");
            }
        });

        monthYearPanel.add(monthLabel);
        monthYearPanel.add(yearLabel);

        JButton prevButton = new JButton("<<");
        JButton nextButton = new JButton(">>");

        prevButton.addActionListener(e -> {
            currentCalendar.add(Calendar.MONTH, -1);
            displayCalendar();
        });

        nextButton.addActionListener(e -> {
            currentCalendar.add(Calendar.MONTH, 1);
            displayCalendar();
        });

        panel.add(prevButton, BorderLayout.WEST);
        panel.add(monthYearPanel, BorderLayout.CENTER);
        panel.add(nextButton, BorderLayout.EAST);
        return panel;
    }

    private void showDropdownSelection(String type) {
        JDialog selectionDialog = new JDialog(dialog, "Select " + type, true);
        selectionDialog.setLayout(new BorderLayout());
        selectionDialog.setSize(200, 250);
        selectionDialog.setLocationRelativeTo(dialog);

        JPanel panel = new JPanel(new GridLayout(0, 1));
        JScrollPane scrollPane = new JScrollPane(panel);

        if (Objects.equals(type, "month")) {
            String[] months = { "January", "February", "March", "April", "May", "June", "July", "August", "September",
                    "October", "November", "December" };
            for (int i = 0; i < 12; i++) {
                final int monthIndex = i;
                JButton monthButton = new JButton(months[i]);
                monthButton.addActionListener(e -> {
                    currentCalendar.set(Calendar.MONTH, monthIndex);
                    displayCalendar();
                    selectionDialog.dispose();
                });
                panel.add(monthButton);
            }
        } else if (Objects.equals(type, "year")) {
            int currentYear = currentCalendar.get(Calendar.YEAR);
            DefaultListModel<String> listModel = new DefaultListModel<>();
            int startYear = currentYear - 50;
            int endYear = currentYear + 50;

            for (int year = startYear; year <= endYear; year++) {
                listModel.addElement(String.valueOf(year));
            }

            JList<String> yearList = new JList<>(listModel);
            yearList.setCellRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                        boolean isSelected, boolean cellHasFocus) {
                    Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                    if (Integer.parseInt(value.toString()) == currentYear) {
                        c.setForeground(Color.BLUE);
                        c.setFont(c.getFont().deriveFont(Font.BOLD));
                    }
                    return c;
                }
            });

            yearList.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) {
                        int selectedYear = Integer.parseInt(yearList.getSelectedValue());
                        currentCalendar.set(Calendar.YEAR, selectedYear);
                        displayCalendar();
                        selectionDialog.dispose();
                    }
                }
            });
            panel.add(yearList);

            // Center the list on the current year
            yearList.ensureIndexIsVisible(listModel.indexOf(String.valueOf(currentYear)) - 5);

        }

        selectionDialog.add(scrollPane, BorderLayout.CENTER);
        selectionDialog.setVisible(true);
    }

    private JPanel createCalendarPanel() {
        JPanel panel = new JPanel(new GridLayout(7, 7, 2, 2));
        panel.setBackground(Color.WHITE);

        String[] headers = { "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat" };
        for (String header : headers) {
            JLabel label = new JLabel(header, JLabel.CENTER);
            label.setForeground(Color.RED);
            panel.add(label);
        }

        for (int i = 0; i < 42; i++) {
            dayButtons[i] = new JButton();
            dayButtons[i].setFocusPainted(false);
            dayButtons[i].setBackground(Color.LIGHT_GRAY);
            dayButtons[i].setBorderPainted(false);
            dayButtons[i].addActionListener(e -> {
                day = e.getActionCommand();
                if (!day.isEmpty()) {
                    int selectedDay = Integer.parseInt(day);
                    currentCalendar.set(Calendar.DAY_OF_MONTH, selectedDay);
                    selectedDate = new java.text.SimpleDateFormat("yyyy-MM-dd, E").format(currentCalendar.getTime());
                    targetTextField.setText(selectedDate);
                    dialog.dispose();
                }
            });
            panel.add(dayButtons[i]);
        }
        displayCalendar();
        return panel;
    }

    private void displayCalendar() {

        // Get the current date for highlighting today
        LocalDate today = LocalDate.now();
        LocalDate selected = null;
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        // Safely parse the selected date from the text field
        String textFromTextField = targetTextField.getText();
        if (textFromTextField != null && !textFromTextField.isEmpty()) {
            try {
                // Split by comma and format to ensure consistency
                String datePart = textFromTextField.split(",")[0].trim();
                selected = LocalDate.parse(datePart, formatter);
            } catch (Exception e) {
                // Handle parsing errors if the format is invalid
                selected = null;
            }
        }

        Calendar calendarForDisplay = (Calendar) currentCalendar.clone();
        calendarForDisplay.set(Calendar.DAY_OF_MONTH, 1);
        int dayOfWeek = calendarForDisplay.get(Calendar.DAY_OF_WEEK);
        int daysInMonth = calendarForDisplay.getActualMaximum(Calendar.DAY_OF_MONTH);

        for (int i = 0; i < 42; i++) {
            JButton button = dayButtons[i];
            button.setText("");
            button.setBackground(Color.WHITE); // Reset color
            button.setBorderPainted(true); // Ensure border is visible for highlighting

            if (i >= dayOfWeek - 1 && i < dayOfWeek - 1 + daysInMonth) {
                int dayOfMonth = i - (dayOfWeek - 1) + 1;
                button.setText(String.valueOf(dayOfMonth));

                LocalDate calendarDate = LocalDate.of(
                        currentCalendar.get(Calendar.YEAR),
                        currentCalendar.get(Calendar.MONTH) + 1,
                        dayOfMonth);

                // Highlight the current day
                if (calendarDate.isEqual(today)) {
                    button.setBackground(Color.BLUE);
                }

                // Highlight the selected day
                if (selected != null && calendarDate.isEqual(selected)) {
                    button.setBackground(Color.CYAN);
                }
            }
        }

        monthLabel.setText(new java.text.SimpleDateFormat("MMMM").format(currentCalendar.getTime()));
        yearLabel.setText(new java.text.SimpleDateFormat("yyyy").format(currentCalendar.getTime()));

        if (Objects.equals(
                new java.text.SimpleDateFormat("MMMM yyyy").format(currentCalendar.getTime()),
                new java.text.SimpleDateFormat("MMMM yyyy").format(new GregorianCalendar().getTime()))) {
            monthLabel.setForeground(Color.BLUE);
            yearLabel.setForeground(Color.BLUE);
        } else {
            monthLabel.setForeground(Color.BLACK);
            yearLabel.setForeground(Color.BLACK);
        }
    }

    public void showPicker() {
        dialog.setVisible(true);
    }
}
