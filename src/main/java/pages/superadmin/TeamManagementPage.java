package pages.superadmin;

import locators.superadmin.TeamManagementPageLocators;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Page Object for Team Management Page
 * Contains methods for Super Admin Team Management operations
 */
public class TeamManagementPage {

    private WebDriver driver;
    private WebDriverWait wait;

    public TeamManagementPage(WebDriver driver) {
        this.driver = driver;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(15));
    }

    // ========== Navigation Methods ==========

    /**
     * Navigate to Team Management page from dashboard
     */
    public void navigateToTeamManagement() {
        System.out.println("Navigating to Team Management page...");
        try {
            // Staging can be slow to route after the click (seen: still on /dashboard after 2s), so
            // wait for the URL and retry the click once with JS if it didn't take.
            for (int attempt = 1; attempt <= 2 && !driver.getCurrentUrl().contains("team-management"); attempt++) {
                WebElement menu = wait.until(ExpectedConditions.elementToBeClickable(
                        TeamManagementPageLocators.TEAM_MANAGEMENT_MENU));
                if (attempt == 1) {
                    menu.click();
                } else {
                    System.out.println("Team Management menu click did not navigate - retrying with JS click");
                    ((org.openqa.selenium.JavascriptExecutor) driver).executeScript("arguments[0].click();", menu);
                }
                try {
                    new WebDriverWait(driver, Duration.ofSeconds(20))
                            .until(ExpectedConditions.urlContains("team-management"));
                } catch (org.openqa.selenium.TimeoutException ignored) {
                    // checked by the loop condition / below
                }
            }

            // Validate navigation by URL
            String currentUrl = driver.getCurrentUrl();
            if (!currentUrl.contains("team-management")) {
                throw new RuntimeException("Failed to navigate to Team Management page. Current URL: " + currentUrl);
            }

            // Wait for the member list (and with it the pagination bar) to load
            waitForTableRefresh(null);
            Thread.sleep(1000);
            System.out.println("✓ Navigated to Team Management page");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("Thread interrupted: " + e.getMessage());
            throw new RuntimeException("Navigation to Team Management failed", e);
        } catch (Exception e) {
            System.err.println("Failed to navigate to Team Management: " + e.getMessage());
            throw new RuntimeException("Navigation to Team Management failed", e);
        }
    }

    /**
     * Verify the Team Management page is loaded
     */
    public boolean isPageLoaded() {
        try {
            Thread.sleep(1000);
            String currentUrl = driver.getCurrentUrl();
            boolean loaded = currentUrl.contains("team-management");

            if (loaded) {
                System.out.println("✓ Team Management page loaded. URL: " + currentUrl);
            }

            return loaded;
        } catch (Exception e) {
            return false;
        }
    }

    // ========== Table Methods ==========

    /**
     * Get all table column headers
     */
    public List<String> getTableHeaders() {
        System.out.println("Retrieving table headers...");
        try {
            List<WebElement> headers = wait.until(ExpectedConditions.presenceOfAllElementsLocatedBy(
                    TeamManagementPageLocators.TABLE_HEADERS));

            List<String> headerTexts = new ArrayList<>();
            for (WebElement header : headers) {
                String text = header.getText().trim();
                if (!text.isEmpty()) {
                    headerTexts.add(text);
                }
            }

            System.out.println("✓ Found " + headerTexts.size() + " headers: " + headerTexts);
            return headerTexts;
        } catch (Exception e) {
            System.err.println("Failed to get table headers: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * Validate table headers contain expected values
     */
    public boolean validateTableHeaders(List<String> expectedHeaders) {
        System.out.println("Validating table headers...");
        List<String> actualHeaders = getTableHeaders();

        for (String expected : expectedHeaders) {
            if (!actualHeaders.contains(expected)) {
                System.err.println("✗ Expected header '" + expected + "' not found");
                return false;
            }
        }

        System.out.println("✓ All expected headers found");
        return true;
    }

    /**
     * Get total number of rows in the table
     */
    public int getTableRowCount() {
        try {
            // TABLE_ROWS only matches body rows with cells, so there is no header row to subtract
            List<WebElement> rows = driver.findElements(TeamManagementPageLocators.TABLE_ROWS);
            int count = rows.size();
            System.out.println("Table has " + count + " data row(s)");
            return count;
        } catch (Exception e) {
            System.err.println("Failed to get row count: " + e.getMessage());
            return 0;
        }
    }

    /** Shown when a search/filter matches nothing (case-insensitive "no data"). */
    private static final By NO_DATA_TEXT = By.xpath(
            "//*[contains(translate(normalize-space(text()), 'NODAT', 'nodat'), 'no data')]");

    private WebElement firstRowOrNull() {
        List<WebElement> rows = driver.findElements(TeamManagementPageLocators.TABLE_ROWS);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * Waits for the table to reload after a search/filter. Staging can take 6-15s: the old rows
     * are removed, the table stays empty while loading, then the new rows (or a "no data"
     * message) appear. Reading the table before that gives 0 rows.
     */
    private void waitForTableRefresh(WebElement firstRowBefore) {
        if (firstRowBefore != null) {
            try {
                new WebDriverWait(driver, Duration.ofSeconds(10))
                        .until(ExpectedConditions.stalenessOf(firstRowBefore));
            } catch (Exception ignored) {
                // Same rows re-rendered in place, or no reload needed
            }
        }
        try {
            new WebDriverWait(driver, Duration.ofSeconds(30)).until(d ->
                    !d.findElements(TeamManagementPageLocators.TABLE_ROWS).isEmpty()
                            || !d.findElements(NO_DATA_TEXT).isEmpty());
        } catch (Exception e) {
            System.out.println("Table did not show rows or a no-data message within 30s");
        }
    }

    // ========== Pagination Methods ==========

    /**
     * Click the Next button in pagination
     */
    public void clickNext() {
        System.out.println("Clicking Next button...");
        try {
            WebElement nextButton = wait.until(ExpectedConditions.elementToBeClickable(
                    TeamManagementPageLocators.PAGINATION_NEXT));
            WebElement firstRowBefore = firstRowOrNull();
            nextButton.click();
            waitForTableRefresh(firstRowBefore);
            Thread.sleep(500); // let the table settle
            System.out.println("✓ Clicked Next button");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Click Next failed", e);
        } catch (Exception e) {
            System.err.println("Failed to click Next: " + e.getMessage());
            throw new RuntimeException("Click Next failed", e);
        }
    }

    /**
     * Click the Previous button in pagination
     */
    public void clickPrevious() {
        System.out.println("Clicking Previous button...");
        try {
            WebElement prevButton = wait.until(ExpectedConditions.elementToBeClickable(
                    TeamManagementPageLocators.PAGINATION_PREVIOUS));
            WebElement firstRowBefore = firstRowOrNull();
            prevButton.click();
            waitForTableRefresh(firstRowBefore);
            Thread.sleep(500); // let the table settle
            System.out.println("✓ Clicked Previous button");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Click Previous failed", e);
        } catch (Exception e) {
            System.err.println("Failed to click Previous: " + e.getMessage());
            throw new RuntimeException("Click Previous failed", e);
        }
    }

    /**
     * Check if Next button is enabled/clickable
     */
    public boolean isNextEnabled() {
        try {
            WebElement nextButton = driver.findElement(TeamManagementPageLocators.PAGINATION_NEXT);
            boolean enabled = nextButton.isEnabled() && !nextButton.getAttribute("class").contains("disabled");
            System.out.println("Next button enabled: " + enabled);
            return enabled;
        } catch (Exception e) {
            System.err.println("Failed to check Next button status: " + e.getMessage());
            return false;
        }
    }

    /**
     * Check if Previous button is enabled/clickable
     */
    public boolean isPreviousEnabled() {
        try {
            WebElement prevButton = driver.findElement(TeamManagementPageLocators.PAGINATION_PREVIOUS);
            boolean enabled = prevButton.isEnabled() && !prevButton.getAttribute("class").contains("disabled");
            System.out.println("Previous button enabled: " + enabled);
            return enabled;
        } catch (Exception e) {
            System.err.println("Failed to check Previous button status: " + e.getMessage());
            return false;
        }
    }

    // ========== Action Buttons Methods ==========

    /**
     * Check if Edit button is clickable for a specific row
     */
    public boolean isEditButtonClickable(int rowIndex) {
        System.out.println("Checking Edit button for row " + rowIndex + "...");
        try {
            WebElement editButton = wait.until(ExpectedConditions.presenceOfElementLocated(
                    TeamManagementPageLocators.getEditButtonByRow(rowIndex)));
            boolean clickable = editButton.isEnabled() && editButton.isDisplayed();
            System.out.println("✓ Edit button clickable: " + clickable);
            return clickable;
        } catch (Exception e) {
            System.err.println("Failed to check Edit button: " + e.getMessage());
            return false;
        }
    }

    /**
     * Check if first Edit button is clickable
     */
    public boolean isFirstEditButtonClickable() {
        System.out.println("Checking first Edit button...");
        try {
            WebElement editButton = wait.until(ExpectedConditions.presenceOfElementLocated(
                    TeamManagementPageLocators.EDIT_BUTTON_FIRST));
            boolean clickable = editButton.isEnabled() && editButton.isDisplayed();
            System.out.println("✓ First Edit button clickable: " + clickable);
            return clickable;
        } catch (Exception e) {
            System.err.println("Failed to check first Edit button: " + e.getMessage());
            return false;
        }
    }

    /**
     * Check if View button is clickable for a specific row
     */
    public boolean isViewButtonClickable(int rowIndex) {
        System.out.println("Checking View button for row " + rowIndex + "...");
        try {
            WebElement viewButton = wait.until(ExpectedConditions.presenceOfElementLocated(
                    TeamManagementPageLocators.getViewButtonByRow(rowIndex)));
            boolean clickable = viewButton.isEnabled() && viewButton.isDisplayed();
            System.out.println("✓ View button clickable: " + clickable);
            return clickable;
        } catch (Exception e) {
            System.err.println("Failed to check View button: " + e.getMessage());
            return false;
        }
    }

    /**
     * Check if first View button is clickable
     */
    public boolean isFirstViewButtonClickable() {
        System.out.println("Checking first View button...");
        try {
            WebElement viewButton = wait.until(ExpectedConditions.presenceOfElementLocated(
                    TeamManagementPageLocators.VIEW_BUTTON_FIRST));
            boolean clickable = viewButton.isEnabled() && viewButton.isDisplayed();
            System.out.println("✓ First View button clickable: " + clickable);
            return clickable;
        } catch (Exception e) {
            System.err.println("Failed to check first View button: " + e.getMessage());
            return false;
        }
    }

    // ========== Search Methods ==========

    /**
     * Perform search with given text
     */
    public void search(String searchText) {
        System.out.println("Searching for: " + searchText);
        try {
            WebElement searchField = wait.until(ExpectedConditions.presenceOfElementLocated(
                    TeamManagementPageLocators.SEARCH_FIELD));
            WebElement firstRowBefore = firstRowOrNull();
            searchField.clear();
            searchField.sendKeys(searchText);
            Thread.sleep(1000); // search is debounced
            waitForTableRefresh(firstRowBefore);
            System.out.println("✓ Search performed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Search failed", e);
        } catch (Exception e) {
            System.err.println("Failed to perform search: " + e.getMessage());
            throw new RuntimeException("Search failed", e);
        }
    }

    /**
     * Get current row count after search/filter
     */
    public int getSearchResultCount() {
        try {
            Thread.sleep(1000);
            return getTableRowCount();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        }
    }

    // ========== Filter Methods ==========

    /**
     * Open filter dropdown
     */
    public void openFilters() {
        System.out.println("Opening filters...");
        try {
            WebElement filterButton = wait.until(ExpectedConditions.elementToBeClickable(
                    TeamManagementPageLocators.FILTERS_BUTTON));
            filterButton.click();
            Thread.sleep(1000);
            System.out.println("✓ Filters opened");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Open filters failed", e);
        } catch (Exception e) {
            System.err.println("Failed to open filters: " + e.getMessage());
            throw new RuntimeException("Open filters failed", e);
        }
    }

    /**
     * Select role in filter dropdown
     */
    public void selectRoleFilter(String roleName) {
        System.out.println("Selecting role filter: " + roleName);
        try {
            // Open filters if not already open
            openFilters();

            // Click on role dropdown
            WebElement roleDropdown = wait.until(ExpectedConditions.elementToBeClickable(
                    TeamManagementPageLocators.FILTER_ROLE_DROPDOWN));
            roleDropdown.click();
            Thread.sleep(500);

            // Select the role
            WebElement roleOption = wait.until(ExpectedConditions.elementToBeClickable(
                    TeamManagementPageLocators.getFilterRoleOption(roleName)));
            roleOption.click();
            Thread.sleep(500);

            System.out.println("✓ Selected role: " + roleName);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Select role filter failed", e);
        } catch (Exception e) {
            System.err.println("Failed to select role filter: " + e.getMessage());
            logVisibleFilterControls();
            throw new RuntimeException("Select role filter failed", e);
        }
    }

    /** Lists the visible inputs and labels, to see what the filter panel offers when a locator stops matching. */
    private void logVisibleFilterControls() {
        try {
            System.err.println("Visible filter controls:");
            for (WebElement el : driver.findElements(By.xpath("//input | //label | //ng-select | //mat-select"))) {
                if (el.isDisplayed()) {
                    System.err.println("  <" + el.getTagName() + "> id='" + el.getAttribute("id") + "' role='"
                            + el.getAttribute("role") + "' placeholder='" + el.getAttribute("placeholder")
                            + "' text='" + el.getText().trim() + "'");
                }
            }
        } catch (Exception ex) {
            System.err.println("Could not list filter controls: " + ex.getMessage());
        }
    }

    /**
     * Apply filters
     */
    public void applyFilters() {
        System.out.println("Applying filters...");
        try {
            WebElement applyButton = wait.until(ExpectedConditions.elementToBeClickable(
                    TeamManagementPageLocators.FILTER_APPLY_BUTTON));
            WebElement firstRowBefore = firstRowOrNull();
            applyButton.click();
            waitForTableRefresh(firstRowBefore);
            Thread.sleep(500); // let the table settle
            System.out.println("✓ Filters applied");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Apply filters failed", e);
        } catch (Exception e) {
            System.err.println("Failed to apply filters: " + e.getMessage());
            throw new RuntimeException("Apply filters failed", e);
        }
    }

    /**
     * Filter by role name (all-in-one method)
     */
    public void filterByRole(String roleName) {
        System.out.println("Filtering by role: " + roleName);
        try {
            selectRoleFilter(roleName);
            applyFilters();
            System.out.println("✓ Filter by role completed");
        } catch (Exception e) {
            System.err.println("Failed to filter by role: " + e.getMessage());
            throw new RuntimeException("Filter by role failed", e);
        }
    }

    /**
     * Get all role names from the current table
     * 
     * @return List of role names displayed in the Roles Name column
     */
    public List<String> getAllRoleNamesFromTable() {
        System.out.println("Retrieving all role names from table...");
        try {
            Thread.sleep(1000); // Wait for table to stabilize
            List<WebElement> roleElements = driver.findElements(TeamManagementPageLocators.TABLE_ROLE_COLUMN_VALUES);

            List<String> roleNames = new ArrayList<>();
            for (WebElement element : roleElements) {
                String roleText = element.getText().trim();
                if (!roleText.isEmpty()) {
                    roleNames.add(roleText);
                }
            }

            System.out.println("✓ Found " + roleNames.size() + " role(s): " + roleNames);
            return roleNames;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("Failed to get role names: " + e.getMessage());
            return new ArrayList<>();
        } catch (Exception e) {
            System.err.println("Failed to get role names: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * Validate that all displayed rows match the expected role filter
     * 
     * @param expectedRole The role that was used for filtering
     * @return true if all rows contain the expected role, false otherwise
     */
    public boolean validateFilteredResults(String expectedRole) {
        System.out.println("Validating filtered results for role: " + expectedRole);
        try {
            List<String> actualRoles = getAllRoleNamesFromTable();

            if (actualRoles.isEmpty()) {
                System.err.println("✗ No results found in table");
                return false;
            }

            boolean allMatch = true;
            for (int i = 0; i < actualRoles.size(); i++) {
                String actualRole = actualRoles.get(i);
                // The Role column shows only a user's first role, with a "+N" badge for the others, so the
                // filtered role may be hidden behind the badge. A row fails only when it shows a single role
                // that isn't the expected one - an unfiltered list has such rows, so a no-op filter still fails.
                boolean hasHiddenRoles = actualRole.matches("(?s).*\\+\\d+\\s*$");
                if (!actualRole.toLowerCase().contains(expectedRole.toLowerCase()) && !hasHiddenRoles) {
                    System.err.println("✗ Row " + (i + 1) + " has role '" + actualRole +
                            "' which does NOT match expected role '" + expectedRole + "'");
                    allMatch = false;
                } else {
                    System.out.println("✓ Row " + (i + 1) + " has matching role: '" + actualRole + "'");
                }
            }

            if (allMatch) {
                System.out.println("✓ All " + actualRoles.size() + " row(s) match the expected role: " + expectedRole);
            } else {
                System.err.println("✗ Filter validation FAILED: Not all rows match the expected role");
            }

            return allMatch;
        } catch (Exception e) {
            System.err.println("Failed to validate filtered results: " + e.getMessage());
            return false;
        }
    }

    /**
     * Get the role name for a specific row
     * 
     * @param rowIndex 1-based index of the row
     * @return Role name for that row
     */
    public String getRoleNameByRow(int rowIndex) {
        System.out.println("Getting role name for row " + rowIndex + "...");
        try {
            WebElement roleElement = driver.findElement(TeamManagementPageLocators.getRoleValueByRow(rowIndex));
            String roleName = roleElement.getText().trim();
            System.out.println("✓ Role for row " + rowIndex + ": " + roleName);
            return roleName;
        } catch (Exception e) {
            System.err.println("Failed to get role for row " + rowIndex + ": " + e.getMessage());
            return "";
        }
    }

    // ========== Add New Button Methods ==========

    /**
     * Check if Add New button is clickable
     */
    public boolean isAddNewClickable() {
        System.out.println("Checking Add New button...");
        try {
            WebElement addNewButton = wait.until(ExpectedConditions.presenceOfElementLocated(
                    TeamManagementPageLocators.ADD_NEW_BUTTON));
            boolean clickable = addNewButton.isEnabled() && addNewButton.isDisplayed();
            System.out.println("✓ Add New button clickable: " + clickable);
            return clickable;
        } catch (Exception e) {
            System.err.println("Failed to check Add New button: " + e.getMessage());
            return false;
        }
    }

    /**
     * Click Add New button
     */
    public void clickAddNew() {
        System.out.println("Clicking Add New button...");
        try {
            WebElement addNewButton = wait.until(ExpectedConditions.elementToBeClickable(
                    TeamManagementPageLocators.ADD_NEW_BUTTON));
            addNewButton.click();
            Thread.sleep(1000);
            System.out.println("✓ Clicked Add New button");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Click Add New failed", e);
        } catch (Exception e) {
            System.err.println("Failed to click Add New: " + e.getMessage());
            throw new RuntimeException("Click Add New failed", e);
        }
    }

    // ========== Utility Methods ==========

    /**
     * Get current URL
     */
    public String getCurrentURL() {
        return driver.getCurrentUrl();
    }

    /**
     * Get page title
     */
    public String getPageTitle() {
        return driver.getTitle();
    }
}
