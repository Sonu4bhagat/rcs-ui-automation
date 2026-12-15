package helpers;

import locators.ccs.CCSUsersPageLocators;
import locators.common.DashboardPageLocators;
import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;
import pages.ccs.CCSLivePage;
import pages.ccs.CCSUsersPage;
import pages.enterprise.ServicesPage;
import utils.ExtentReportManager;
import utils.TestUtil;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Helper class for CCS project testing
 * Contains reusable methods for the Enterprise -> CCS SSO -> CCS-Live flow, tab handling and CCS-Live Users management
 */
public class CCSTestHelper {

    // Enterprise sidebar items expected for the CCS Enterprise user
    public static final String[] ENTERPRISE_NAV_ITEMS = { "Dashboard", "Services", "Wallet", "Rate Card",
            "Reports", "Control Center" };

    private WebDriver driver;
    private ServicesPage servicesPage;
    private CCSLivePage ccsLivePage;
    // Set once an agent was deleted to free a slot - a retried test must not delete a second agent
    private boolean agentDeleted;

    // Agent created by CCSEnterpriseUsers (Part B) in this execution - shared with the later CCS parts, which run
    // in the same JVM but in their own browser
    private static volatile String createdAgentName;
    private static volatile String createdAgentEmail;
    // Queue created by CCSEnterpriseCallFlow (Part C) in this execution - reused by Part D
    private static volatile String createdQueueName;
    // Campaign created by CCSEnterpriseCampaign (Part D) in this execution - reused by Part E
    private static volatile String createdCampaignName;
    // Set when every test of CCSEnterpriseAgentTab (Part E) passed in this execution - CCSCleanup runs only then
    private static volatile boolean agentTabCompleted;

    public CCSTestHelper(WebDriver driver) {
        this.driver = driver;
        this.servicesPage = new ServicesPage(driver);
        this.ccsLivePage = new CCSLivePage(driver);
    }

    /** Role badge text under the user name in the Vault header (e.g. "enterprise"). */
    public String getUserRoleBadge() {
        return new WebDriverWait(driver, Duration.ofSeconds(10))
                .until(ExpectedConditions.visibilityOfElementLocated(DashboardPageLocators.USER_ROLE_BADGE))
                .getText().trim();
    }

    /** Returns the Enterprise sidebar items from {@link #ENTERPRISE_NAV_ITEMS} that are not displayed. */
    public List<String> getMissingEnterpriseNavItems() {
        List<String> missing = new ArrayList<>();
        for (String item : ENTERPRISE_NAV_ITEMS) {
            if (!isNavItemDisplayed(item)) {
                missing.add(item);
            }
        }
        return missing;
    }

    public boolean isNavItemDisplayed(String itemText) {
        try {
            By item = By.xpath("//span[normalize-space()='" + itemText + "'] | //a[normalize-space()='" + itemText + "']");
            new WebDriverWait(driver, Duration.ofSeconds(10))
                    .until(d -> d.findElements(item).stream().anyMatch(e -> e.isDisplayed()));
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Services -> CCS card -> CCS service account list (skips navigation when already there). */
    public void openCCSServiceAccountList() {
        if (driver.getCurrentUrl().contains("/services/CCS")) {
            return;
        }
        servicesPage.clickServicesTab();
        // On slow staging loads the View Details click can land before the page reacts to it - retry once
        for (int attempt = 1; attempt <= 2; attempt++) {
            servicesPage.clickServiceCardViewDetails("CCS");
            try {
                new WebDriverWait(driver, Duration.ofSeconds(20)).until(ExpectedConditions.urlContains("/services/CCS"));
                break;
            } catch (TimeoutException e) {
                System.out.println("[WARN] CCS View Details did not open the account list (attempt " + attempt + ")");
            }
        }
        servicesPage.waitForServiceDetailsPageLoad();
        System.out.println("Navigated to CCS service account list");
    }

    /**
     * Clicks the CCS SSO icon of {@code row} once and waits for the CCS-Live tab to open.
     * Stays on the current (Vault) tab and returns the handles of the newly opened tab(s).
     */
    public List<String> clickSSOAndWaitForNewTab(int row) {
        Set<String> handlesBefore = new HashSet<>(driver.getWindowHandles());
        servicesPage.clickSSOIcon(row);
        return ccsLivePage.waitForNewTabs(handlesBefore);
    }

    /** Switches to a tab opened by an earlier test, failing clearly if it was never opened or is closed. */
    public void switchToTab(String handle) {
        Assert.assertNotNull(handle, "CCS-Live tab was not opened by an earlier test");
        Assert.assertTrue(driver.getWindowHandles().contains(handle), "CCS-Live tab is no longer open");
        driver.switchTo().window(handle);
    }

    /**
     * Setup for the CCS parts after Part A: logs in with the CCS Enterprise credentials (CCSUser), opens
     * Services -> CCS and SSOs into CCS-Live with the first non-failed service account - the same flow Part A
     * verifies. Leaves the driver on the CCS-Live dashboard tab and returns its handle.
     */
    public String openCCSLiveDashboard() {
        // Log in only when the Vault login form is shown - a browser already signed in goes straight to Services.
        // Wait until the page shows one or the other: the login form is drawn a moment after the page loads.
        boolean loginFormShown = new WebDriverWait(driver, Duration.ofSeconds(30)).until(d -> {
            if (d.findElements(locators.common.LoginPageLocators.EMAIL_INPUT).stream().anyMatch(e -> e.isDisplayed())) {
                return Boolean.TRUE;
            }
            if (!d.findElements(locators.common.LoginPageLocators.ENTERPRISE_DASHBOARD).isEmpty()) {
                return Boolean.FALSE;
            }
            return null; // page still loading - keep waiting
        });
        if (loginFormShown) {
            new pages.common.LoginPage(driver).loginWithCCSEnterpriseCredentials();
        } else {
            System.out.println("[CCS] Vault already signed in - no new login");
        }
        openCCSServiceAccountList();
        int row = servicesPage.findFirstNonFailedServiceRow();
        Assert.assertTrue(row != -1, "No non-failed CCS service account found");
        Assert.assertTrue(servicesPage.isSSOIconAvailable(row), "CCS SSO icon is not available");
        String ccsTab = clickSSOAndWaitForNewTab(row).get(0);
        driver.switchTo().window(ccsTab);
        Assert.assertTrue(ccsLivePage.waitForLiveDashboard(),
                "SSO did not reach the CCS-Live dashboard. URL: " + ccsLivePage.getSafeCurrentUrl());
        return ccsTab;
    }

    /** True when a user with this email (CCS-Live Username) is listed. Must be called on the Users list. */
    public boolean isEmailRegistered(CCSUsersPage usersPage, String email) {
        int rows = usersPage.searchUsers(CCSUsersPageLocators.SEARCH_BY_USER_NAME, email);
        boolean registered = false;
        for (int i = 1; i <= rows; i++) {
            if (usersPage.getCellText(i, CCSUsersPageLocators.COL_USERNAME).equalsIgnoreCase(email)) {
                registered = true;
                break;
            }
        }
        usersPage.clearSearch();
        System.out.println("Email " + email + " registered: " + registered);
        return registered;
    }

    /**
     * Returns {@code preferredEmail} when it is not registered; otherwise a unique plus-alias of it
     * (e.g. sonu.bhagat+NNNNNN@altiquence.com) that is not registered either. Must be called on the Users list.
     */
    public String resolveAvailableEmail(CCSUsersPage usersPage, String preferredEmail) {
        String email = preferredEmail;
        for (int attempt = 1; attempt <= 5 && isEmailRegistered(usersPage, email); attempt++) {
            email = TestUtil.getUniqueAliasEmail(preferredEmail);
            System.out.println("Email already registered - generated unique email: " + email);
        }
        return email;
    }

    /** Opens the CCS-Live Users list unless it is already shown. */
    public void openUsersListIfNeeded(CCSUsersPage usersPage) {
        if (!usersPage.isOnUsersList()) {
            usersPage.openUsersTab();
        }
    }

    /** Fills the Add User form with an Agent user using WebRTC. */
    public void fillAgentForm(CCSUsersPage usersPage, String name, String contact, String email) {
        usersPage.enterName(name);
        usersPage.enterContactNumber(contact);
        usersPage.enterEmail(email);
        usersPage.selectRole("Agent");
        usersPage.setCallMode(true, false);
    }

    /** Asserts the Add User form still holds the given Agent / WebRTC user. */
    public void assertFormHoldsUser(CCSUsersPage usersPage, String name, String contact, String email) {
        Assert.assertEquals(usersPage.getFieldValue(CCSUsersPageLocators.NAME_INPUT), name, "Name not retained");
        Assert.assertEquals(usersPage.getFieldValue(CCSUsersPageLocators.CONTACT_NUMBER_INPUT), contact, "Contact not retained");
        Assert.assertEquals(usersPage.getFieldValue(CCSUsersPageLocators.EMAIL_INPUT), email, "Email not retained");
        Assert.assertEquals(usersPage.getSelectedOption(CCSUsersPageLocators.ROLE_SELECT), "Agent", "Role not retained");
        Assert.assertTrue(usersPage.isChecked(CCSUsersPageLocators.CALL_MODE_WEBRTC), "WebRTC not retained");
        Assert.assertFalse(usersPage.isChecked(CCSUsersPageLocators.CALL_MODE_PHONE), "Phone selected");
    }

    /**
     * Agent limit reached (the account allows 2 agents): leaves the Add User form and deletes the oldest agent.
     * Only once per helper instance (one test class run) - a second limit message means deleting did not free
     * a slot, so the test fails instead of deleting more agents.
     */
    public void freeAgentSlot(CCSUsersPage usersPage, String limitMessage) {
        Assert.assertFalse(agentDeleted, "Limit still reached after deleting an agent - deleting does not free a slot: " + limitMessage);
        ExtentReportManager.logWarning("Agent limit reached ('" + limitMessage + "') - deleting the oldest agent and retrying");
        usersPage.clickCancel();
        usersPage.waitForUsersList();
        int oldestRow = usersPage.findOldestAgentRow();
        Assert.assertTrue(oldestRow != -1, "Agent limit reached but no agent found to delete");
        String deleted = usersPage.deleteUserAtRow(oldestRow);
        agentDeleted = true;
        ExtentReportManager.logWarning("Deleted agent " + deleted + " to free an agent slot");
    }

    /** Records the agent created by Part B so the later CCS parts reuse it instead of creating another. */
    public static void rememberCreatedAgent(String name, String email) {
        createdAgentName = name;
        createdAgentEmail = email;
    }

    /**
     * Name of the agent created by Part B: the one created earlier in this execution, otherwise the latest agent
     * created by Part B in an earlier run (Username is a plus-alias of {@code automationEmail}, highest User Id).
     * Returns null when there is none. Leaves the driver on the Users list when it had to look it up.
     */
    public String getPartBAgentName(CCSUsersPage usersPage, String automationEmail) {
        if (createdAgentName != null) {
            System.out.println("Using the agent created by Part B in this run: " + createdAgentName + " (" + createdAgentEmail + ")");
            return createdAgentName;
        }
        String aliasPrefix = automationEmail.split("@", 2)[0].split("\\+", 2)[0].toLowerCase() + "+";
        openUsersListIfNeeded(usersPage);
        String latestName = null;
        long latestId = -1;
        for (int row = 1; row <= usersPage.getRowCount(); row++) {
            String username = usersPage.getCellText(row, CCSUsersPageLocators.COL_USERNAME).toLowerCase();
            if (!username.startsWith(aliasPrefix)
                    || !usersPage.getCellText(row, CCSUsersPageLocators.COL_ROLE).equalsIgnoreCase("Agent")) {
                continue;
            }
            try {
                long id = Long.parseLong(usersPage.getCellText(row, CCSUsersPageLocators.COL_USER_ID));
                if (id > latestId) {
                    latestId = id;
                    latestName = usersPage.getCellText(row, CCSUsersPageLocators.COL_NAME);
                }
            } catch (NumberFormatException e) {
                // Row without a numeric User Id - not considered
            }
        }
        System.out.println("Latest Part B agent in the Users list: " + latestName + " (User Id " + latestId + ")");
        return latestName;
    }

    public static void markAgentTabCompleted() {
        agentTabCompleted = true;
    }

    public static boolean isAgentTabCompleted() {
        return agentTabCompleted;
    }

    /** Records the campaign created by Part D so Part E reuses it instead of creating another. */
    public static void rememberCreatedCampaign(String name) {
        createdCampaignName = name;
    }

    // Test data created by this execution (null when the part did not create it in this execution) - the only
    // records Part E's cleanup may delete
    public static String getCreatedAgentName() {
        return createdAgentName;
    }

    public static String getCreatedAgentEmail() {
        return createdAgentEmail;
    }

    public static String getCreatedQueueName() {
        return createdQueueName;
    }

    public static String getCreatedCampaignName() {
        return createdCampaignName;
    }

    /**
     * Name of the campaign created by Part D: the one created earlier in this execution, otherwise the newest
     * Running campaign whose name starts with {@code namePrefix}. Returns null when there is none.
     * Leaves the driver on the Campaign list when it had to look it up.
     */
    public String getPartDCampaignName(pages.ccs.CCSCampaignPage campaignPage, String namePrefix) {
        if (createdCampaignName != null) {
            System.out.println("Using the campaign created by Part D in this run: " + createdCampaignName);
            return createdCampaignName;
        }
        campaignPage.openCampaignTab();
        int rows = campaignPage.searchCampaignsByName(namePrefix);
        for (int row = 1; row <= rows; row++) { // the Campaign list shows the newest campaign first
            if (campaignPage.getCellText(row, locators.ccs.CCSCampaignPageLocators.COL_STATUS).equalsIgnoreCase("Running")) {
                String name = campaignPage.getCellText(row, locators.ccs.CCSCampaignPageLocators.COL_CAMPAIGN_NAME);
                System.out.println("Latest Running Part D campaign in the Campaign list: " + name);
                campaignPage.clearSearch();
                return name;
            }
        }
        System.out.println("No Running Part D campaign found in the Campaign list");
        return null;
    }

    /**
     * Re-runs {@code search} until it finds no rows - a list refreshes a moment after a delete, so a single search
     * right after it can still show the deleted row. Returns the last row count (0 when the record is gone).
     */
    public int waitUntilNotListed(java.util.function.IntSupplier search, int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds), Duration.ofSeconds(3))
                    .ignoring(org.openqa.selenium.StaleElementReferenceException.class)
                    .until(d -> search.getAsInt() == 0 ? 0 : null);
        } catch (TimeoutException e) {
            return search.getAsInt();
        }
    }

    /** Records the queue created by Part C so Part D reuses it instead of creating another. */
    public static void rememberCreatedQueue(String name) {
        createdQueueName = name;
    }

    /**
     * Name of the queue created by Part C: the one created earlier in this execution, otherwise the newest queue
     * created by Part C in an earlier run (name starts with {@code namePrefix}, description starts with
     * {@code descriptionPrefix} - copies without that description are skipped). Returns null when there is none.
     * Leaves the driver on the Queue list when it had to look it up.
     */
    public String getPartCQueueName(pages.ccs.CCSQueuePage queuePage, String namePrefix, String descriptionPrefix) {
        if (createdQueueName != null) {
            System.out.println("Using the queue created by Part C in this run: " + createdQueueName);
            return createdQueueName;
        }
        queuePage.openCallFlow();
        queuePage.openQueueTab();
        int rows = queuePage.searchQueuesByName(namePrefix);
        for (int row = 1; row <= rows; row++) { // the Queue list shows the newest queue first
            if (queuePage.getCellText(row, locators.ccs.CCSQueuePageLocators.COL_DESCRIPTION).startsWith(descriptionPrefix)) {
                String name = queuePage.getCellText(row, locators.ccs.CCSQueuePageLocators.COL_NAME);
                System.out.println("Latest Part C queue in the Queue list: " + name);
                queuePage.clearSearch();
                return name;
            }
        }
        System.out.println("No Part C queue found in the Queue list");
        return null;
    }

    // ==================== Cleanup: delete with verification ====================
    // Each returns the outcome for the cleanup report: "DELETED" or "NOT DELETED - <reason>".

    public static final String DELETED = "DELETED";

    /** Deletes the campaign {@code name} and waits until the (reloaded) Campaign list no longer shows it. */
    public String deleteCampaignVerified(pages.ccs.CCSCampaignPage campaignPage, String name) {
        String messages;
        try {
            messages = campaignPage.deleteCampaign(name);
        } catch (RuntimeException e) {
            return "NOT DELETED - " + e.getMessage();
        }
        System.out.println("Delete campaign " + name + ": " + messages);
        // The Campaign list keeps showing a deleted campaign until the page is reloaded - reload before each check
        int stillListed = waitUntilNotListed(() -> {
            ccsLivePage.refresh();
            campaignPage.waitForCampaignList();
            return campaignPage.searchCampaignsByName(name);
        }, 60);
        campaignPage.clearSearch();
        return logOutcome("campaign " + name, stillListed, messages);
    }

    /** Deletes the queue {@code name} and waits until the Queue list no longer shows it. */
    public String deleteQueueVerified(pages.ccs.CCSQueuePage queuePage, String name) {
        String messages;
        try {
            messages = queuePage.deleteQueue(name);
        } catch (RuntimeException e) {
            return "NOT DELETED - " + e.getMessage();
        }
        System.out.println("Delete queue " + name + ": " + messages);
        int stillListed = waitUntilNotListed(() -> queuePage.searchQueuesByName(name), 20);
        queuePage.clearSearch();
        return logOutcome("queue " + name, stillListed, messages);
    }

    /** Deletes the user whose Username is {@code email} (exactly one match) and waits until it is no longer listed. */
    public String deleteAgentVerified(CCSUsersPage usersPage, String email) {
        int rows = usersPage.searchUsers(CCSUsersPageLocators.SEARCH_BY_USER_NAME, email);
        if (rows != 1) {
            usersPage.clearSearch();
            return "NOT DELETED - expected exactly one user, found " + rows;
        }
        String deleted = usersPage.deleteUserAtRow(1);
        Assert.assertEquals(deleted, email, "Deleted a different user");
        usersPage.clearSearch();
        int stillListed = waitUntilNotListed(() -> usersPage.searchUsers(CCSUsersPageLocators.SEARCH_BY_USER_NAME, email), 20);
        usersPage.clearSearch();
        return logOutcome("agent " + email, stillListed, "");
    }

    private static String logOutcome(String record, int stillListed, String messages) {
        if (stillListed == 0) {
            ExtentReportManager.logPass("Deleted " + record);
            return DELETED;
        }
        return "NOT DELETED - still listed" + (messages.isEmpty() ? "" : " (" + messages + ")");
    }

    // ==================== Cleanup: leftover automation records ====================
    // Only records matching the exact shapes the CCS tests create ("CCS <type> " + TestUtil.getRandomName(5)) are
    // treated as automation leftovers; lists show the names in Title Case.

    private static final Pattern AUTOMATION_CAMPAIGN = Pattern.compile("(?i)CCS Campaign [A-Za-z]{5}");
    private static final Pattern AUTOMATION_QUEUE = Pattern.compile("(?i)CCS Queue [A-Za-z]{5}");
    private static final Pattern AUTOMATION_AGENT = Pattern.compile("(?i)CCS Agent [A-Za-z]{5}");
    private static final String AUTOMATION_DESCRIPTION = "created by ccs automation";
    private static final int MAX_CLEANUP_ROUNDS = 10;

    /** Leftover automation campaigns: Campaign Name "CCS Campaign" + 5 letters. */
    public List<String> findLeftoverCampaigns(pages.ccs.CCSCampaignPage campaignPage) {
        List<String> names = new ArrayList<>();
        for (String name : campaignPage.getListedCampaignNames("CCS Campaign")) {
            if (AUTOMATION_CAMPAIGN.matcher(name.trim()).matches()) {
                names.add(name.trim());
            }
        }
        return names;
    }

    /** Leftover automation queues: Name "CCS Queue" + 5 letters and Description "Created by CCS automation ...". */
    public List<String> findLeftoverQueues(pages.ccs.CCSQueuePage queuePage) {
        List<String> names = new ArrayList<>();
        for (Map<String, String> queue : queuePage.getListedQueues("CCS Queue")) {
            String name = queue.get(locators.ccs.CCSQueuePageLocators.COL_NAME).trim();
            String description = queue.get(locators.ccs.CCSQueuePageLocators.COL_DESCRIPTION).trim().toLowerCase();
            if (AUTOMATION_QUEUE.matcher(name).matches() && description.startsWith(AUTOMATION_DESCRIPTION)) {
                names.add(name);
            }
        }
        return names;
    }

    /**
     * Usernames of leftover automation agents: Name "CCS Agent" + 5 letters, Role Agent and a plus-alias Username
     * of {@code automationEmail}. Returns null when {@code automationEmail} is not configured (agents cannot be
     * identified safely).
     */
    public List<String> findLeftoverAgents(CCSUsersPage usersPage, String automationEmail) {
        if (automationEmail == null || !automationEmail.contains("@")) {
            return null;
        }
        String aliasPrefix = automationEmail.split("@", 2)[0].split("\\+", 2)[0].toLowerCase() + "+";
        List<String> emails = new ArrayList<>();
        for (Map<String, String> user : usersPage.getListedUsers(CCSUsersPageLocators.SEARCH_BY_NAME, "CCS Agent")) {
            String name = user.get(CCSUsersPageLocators.COL_NAME).trim();
            String username = user.get(CCSUsersPageLocators.COL_USERNAME).trim();
            if (AUTOMATION_AGENT.matcher(name).matches() && user.get(CCSUsersPageLocators.COL_ROLE).trim().equalsIgnoreCase("Agent")
                    && username.toLowerCase().startsWith(aliasPrefix)) {
                emails.add(username);
            }
        }
        return emails;
    }

    /**
     * Finds and deletes leftover records round by round (a list may show only its first page) until none is found,
     * only failed ones remain, or the round limit is reached. Returns record -> outcome ("DELETED" / "NOT DELETED - ...").
     */
    public Map<String, String> deleteLeftovers(Supplier<List<String>> finder, Function<String, String> deleter) {
        Map<String, String> outcomes = new LinkedHashMap<>();
        for (int round = 1; round <= MAX_CLEANUP_ROUNDS; round++) {
            List<String> targets = new ArrayList<>(finder.get());
            targets.removeIf(t -> outcomes.containsKey(t) && !DELETED.equals(outcomes.get(t))); // no retry of a failed record
            if (targets.isEmpty()) {
                break;
            }
            System.out.println("Leftover records to delete: " + targets);
            for (String target : targets) {
                outcomes.put(target, deleter.apply(target));
            }
        }
        return outcomes;
    }

    /** Asserts exactly one user with {@code email} is listed with the given Name, Contact, Role Agent and WebRTC. */
    public void verifyUserListedOnce(CCSUsersPage usersPage, String name, String contact, String email) {
        openUsersListIfNeeded(usersPage);
        int rows = usersPage.searchUsers(CCSUsersPageLocators.SEARCH_BY_USER_NAME, email);
        Assert.assertEquals(rows, 1, "Expected exactly one user with email " + email);

        String contactCell = usersPage.getCellText(1, CCSUsersPageLocators.COL_CONTACT_NUMBER);
        String agentType = usersPage.getCellText(1, CCSUsersPageLocators.COL_AGENT_TYPE);
        // The Users list shows names in Title Case (e.g. "CCS Agent abcDe" -> "Ccs Agent Abcde")
        String nameCell = usersPage.getCellText(1, CCSUsersPageLocators.COL_NAME);
        Assert.assertTrue(nameCell.equalsIgnoreCase(name), "Name in list: " + nameCell + ", expected: " + name);
        Assert.assertTrue(contactCell.endsWith(contact), "Contact Number in list: " + contactCell);
        Assert.assertEquals(usersPage.getCellText(1, CCSUsersPageLocators.COL_USERNAME), email, "Email in list");
        Assert.assertEquals(usersPage.getCellText(1, CCSUsersPageLocators.COL_ROLE), "Agent", "Role in list");
        Assert.assertTrue(agentType.equalsIgnoreCase("Webrtc"), "Call Mode (Agent Type) in list: " + agentType);
        usersPage.clearSearch();
    }
}
