package helpers;

import locators.rcs.CampaignPageLocators;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chromium.HasCdp;
import org.openqa.selenium.support.ui.FluentWait;
import org.openqa.selenium.support.ui.WebDriverWait;
import pages.rcs.AssistantsPage;
import pages.rcs.CampaignPage;
import pages.rcs.CampaignPage.ActionResult;
import pages.rcs.CampaignPage.CampaignRow;
import pages.rcs.CampaignPage.DrawerTemplate;
import pages.rcs.CampaignPage.UploadSummary;
import pages.rcs.TemplatesPage;
import pages.rcs.TemplatesPage.TemplateRow;
import utils.ConfigReader;
import utils.ExtentReportManager;
import utils.TestUtil;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Helper for RCSCampaignFlowTest: the multi-step parts of the RCS Campaign flow (list download, category /
 * assistant choice, campaign name checks, contacts import, template choice and variables, status polling, date
 * filter, View / Export, Clone) and the state they share across tests.
 * Login and SSO into the RCS portal are reused from {@link RCSAssistantTestHelper} (not duplicated here).
 * Page actions are in {@link CampaignPage}; locators in CampaignPageLocators.
 *
 * Settings (system property, environment variable, config.local.properties or config.properties; defaults below):
 * rcs.campaign.contacts.csv, rcs.download.dir, rcs.campaign.status.poll.seconds, rcs.campaign.status.max.refreshes.
 */
public class RCSCampaignTestHelper {

    /** Columns of the campaign list, in display order. */
    public static final List<String> EXPECTED_LIST_HEADERS = List.of("Campaign Name", "Status", "Assistant Name",
            "Category", "Operator", "Campaign Type", "Template", "Tags", "Start Time", "End Time");

    /** Category preference for the campaign: Transactional first, Promotional when it has no assistant. */
    public static final List<String> CATEGORY_PREFERENCE = List.of("Transactional", "Promotional");

    /** Statuses a campaign may show once sent. */
    public static final Set<String> SENT_STATUSES = Set.of("in progress", "pending", "failed", "completed");
    /** Final statuses the Refresh polling waits for. */
    public static final Set<String> FINAL_STATUSES = Set.of("failed", "completed");
    /** Review statuses of an approved template (the Templates list shows "Close" for approved ones). */
    public static final Set<String> APPROVED_TEMPLATE_STATUSES = Set.of("approved", "close", "closed");
    /** Template types a campaign can use, as the template drawer names them. */
    public static final List<String> SUPPORTED_TEMPLATE_TYPES = List.of("PLAIN_TEXT", "RICH_TEXT", "RICH_CARD",
            "RICH_CARD_CAROUSEL");

    public static final String DEFAULT_CONTACTS_CSV = "src/main/resources/campaign_contacts.csv";
    public static final String DEFAULT_DOWNLOAD_DIR = "target/downloads";
    private static final int NAME_DIGITS = 5;

    /** The contacts CSV as read from disk: its columns, the mobile number column and the valid numbers. */
    public record ContactsCsv(File file, List<String> headers, String mobileHeader, int dataRows, int validNumbers,
            int uniqueValidNumbers, List<String> invalidMasked, String problem) {
        public boolean usable() {
            return problem == null;
        }
    }

    /** Category and assistant chosen for the campaign, and the categories tried before it. */
    public record CategorySelection(String category, String assistantOption, List<String> categoriesWithoutAssistant) {
        /** Assistant name without the operator ("testassistant001 - Jio" -> "testassistant001"). */
        public String assistantName() {
            return assistantOption.split("\\s+-\\s+")[0].trim();
        }
    }

    /** Campaign name checks on the setup form. */
    public record NameValidation(String generatedName, List<String> requiredMessages, String duplicateTried,
            boolean duplicateRejected, List<String> duplicateMessages, boolean generatedAccepted,
            List<String> generatedErrors) {
    }

    /** The file saved by Download. */
    public record DownloadResult(File file, long size, List<String> headerColumns, int dataLines) {
    }

    /** Search by name and the list after clearing it. */
    public record SearchResult(int rowsFull, String searchedName, List<String> namesListed, int rowsAfterClear) {
    }

    /** Contacts import: the columns offered, the one chosen, an error toast and the summary. */
    public record ImportResult(List<String> columnsOffered, String columnChosen, String error, UploadSummary summary) {
    }

    /** Templates offered by Choose Template, checked against the Templates list. */
    public record TemplateCheck(List<DrawerTemplate> offered, List<String> notApproved, List<String> otherAssistant,
            List<String> notInTemplateList) {
    }

    /** What the Setup / Edit / Clone form shows. */
    public record CampaignForm(String name, String category, String assistant, String fileName, String mobileColumn,
            int validRecords, String template, List<String> variables, boolean capabilityCheck) {
    }

    /** Status polling with the toolbar Refresh. */
    public record StatusPoll(List<String> statusesSeen, int refreshes, String finalStatus) {
        public boolean reachedFinal() {
            return isFinal(finalStatus);
        }
    }

    /** "Last 7 Days" result: the range shown, the range expected in the browser time zone, and the rows. */
    public record DateFilterResult(String zone, LocalDate today, LocalDate shownFrom, LocalDate shownTo,
            List<CampaignRow> rows, List<String> startedBeforeRange, List<String> startingAfterRange,
            List<String> withoutStartTime) {
    }

    /** Clone of a Completed campaign. */
    public record CloneResult(CampaignRow source, String newName, boolean nameEmptyOnOpen, boolean duplicateRejected,
            List<String> duplicateMessages, boolean sendDisabledForDuplicate, CampaignForm form, ActionResult send,
            CampaignRow listed) {
    }

    private final WebDriver driver;
    private final RCSAssistantTestHelper portalHelper;
    private final CampaignPage campaignPage;
    private final AssistantsPage assistantsPage;

    private final Set<String> generatedNames = new HashSet<>();
    private final Set<String> knownCampaignNames = new HashSet<>();
    private String campaignListUrl;
    private CategorySelection selection;
    private ContactsCsv contactsCsv;
    private ImportResult importResult;
    private DrawerTemplate chosenTemplate;
    private Map<String, TemplateRow> templateSnapshot;

    public RCSCampaignTestHelper(WebDriver driver) {
        this.driver = driver;
        this.portalHelper = new RCSAssistantTestHelper(driver);
        this.campaignPage = new CampaignPage(driver);
        this.assistantsPage = portalHelper.getAssistantsPage();
    }

    // ==================== Enterprise portal -> RCS portal (reused) ====================

    public void loginAsEnterprise() {
        portalHelper.loginAsEnterprise();
    }

    public void navigateToServices() {
        portalHelper.navigateToServices();
    }

    public void openRCSService() {
        portalHelper.openRCSService();
    }

    public int identifyActiveServiceAccount() {
        return portalHelper.identifyActiveServiceAccount();
    }

    public boolean performSSO() {
        return portalHelper.performSSO();
    }

    public boolean validateRCSPortalRedirection() {
        return portalHelper.validateRCSPortalRedirection();
    }

    public void logoutFromRCSPortal() {
        ExtentReportManager.logStep("Logout from RCS Portal");
        assistantsPage.logoutFromRCSPortal();
    }

    public boolean isLoggedOut() {
        return assistantsPage.isLoggedOut();
    }

    public void closeRCSPortalAndSwitchBack() {
        portalHelper.closeRCSPortalAndSwitchBack();
    }

    // ==================== Campaign list ====================

    /** Opens Campaign from the side menu and remembers the list URL and the names listed. */
    public void navigateToCampaigns() {
        ExtentReportManager.logStep("Navigate to Campaign");
        campaignListUrl = campaignPage.navigateToCampaigns();
        rememberListedNames();
        ExtentReportManager.logPass("Campaign list opened: " + campaignListUrl);
    }

    /** True once the Campaign list has been reached in this run. */
    public boolean isCampaignListReachable() {
        return campaignListUrl != null;
    }

    /** Back to a fresh list through the side menu (no browser reload): search, filters and date range dropped. */
    public void backToCampaignList() {
        campaignPage.navigateToCampaigns();
        rememberListedNames();
    }

    /** Full list in place: clears the search and filters, or opens the list again when elsewhere. */
    public void resetCampaignList() {
        if (!campaignPage.isOnCampaignList()) {
            backToCampaignList();
            return;
        }
        campaignPage.clearSearch();
        campaignPage.clearAllFiltersIfApplied();
    }

    private void rememberListedNames() {
        campaignPage.getRows().forEach(r -> knownCampaignNames.add(r.name()));
    }

    /** Name of a listed campaign to search for (the first row), or null when the list is empty. */
    public String pickListedCampaignName() {
        List<CampaignRow> rows = campaignPage.getRows();
        return rows.isEmpty() ? null : rows.get(0).name();
    }

    /** Searches an existing name, reads the names listed, then clears the search and counts the rows again. */
    public SearchResult searchAndClear(String name) {
        int full = campaignPage.getRowCount();
        ExtentReportManager.logStep("Search campaigns for: " + name);
        campaignPage.search(name);
        List<String> names = campaignPage.getListedNames();
        ExtentReportManager.logInfo("Listed for '" + name + "': " + names + " (full list " + full + " rows)");
        campaignPage.clearSearch();
        return new SearchResult(full, name, names, campaignPage.getRowCount());
    }

    // ==================== Download ====================

    /** Download folder from rcs.download.dir (default target/downloads), as an absolute path. */
    public static File downloadDir() {
        return new File(setting("rcs.download.dir", DEFAULT_DOWNLOAD_DIR)).getAbsoluteFile();
    }

    /**
     * Points this browser's downloads at {@link #downloadDir()} (Chrome DevTools, no driver change) and clicks
     * Download; waits for the new, complete file.
     */
    public DownloadResult downloadCampaignList() throws IOException {
        File dir = downloadDir();
        Files.createDirectories(dir.toPath());
        if (!(driver instanceof HasCdp cdp)) {
            throw new IllegalStateException("The browser does not allow setting the download folder: "
                    + driver.getClass().getSimpleName());
        }
        cdp.executeCdpCommand("Browser.setDownloadBehavior",
                Map.of("behavior", "allow", "downloadPath", dir.getAbsolutePath(), "eventsEnabled", true));
        Set<String> before = new HashSet<>(Arrays.asList(Objects.requireNonNullElse(dir.list(), new String[0])));
        // A download with the same name replaces the earlier file, so a file written after the click also counts
        long clickedAt = System.currentTimeMillis() - 2000;

        ExtentReportManager.logStep("Click Download (folder " + dir + ")");
        campaignPage.clickDownload();
        File file = new WebDriverWait(driver, Duration.ofSeconds(45)).pollingEvery(Duration.ofMillis(500)).until(d -> {
            File[] files = dir.listFiles(f -> f.isFile() && (!before.contains(f.getName()) || f.lastModified() >= clickedAt)
                    && !f.getName().endsWith(".crdownload") && !f.getName().endsWith(".tmp") && f.length() > 0);
            return files == null || files.length == 0 ? null : files[0];
        });
        // Let the size settle (the browser may still be writing)
        final long[] size = { -1 };
        new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(500)).until(d -> {
            long now = file.length();
            boolean stable = now == size[0];
            size[0] = now;
            return stable;
        });
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        List<String> header = lines.isEmpty() ? List.of() : splitCsvLine(lines.get(0));
        int dataLines = (int) lines.stream().skip(1).filter(l -> !l.isBlank()).count();
        ExtentReportManager.logInfo("Downloaded " + file.getName() + " (" + file.length() + " bytes, " + dataLines
                + " data lines), header " + header);
        return new DownloadResult(file, file.length(), header, dataLines);
    }

    // ==================== Filters ====================

    /** Applies the Operator filter for {@code operator} (case-insensitive match of the offered options). */
    public String applyOperatorFilter(String operator) {
        List<String> offered = campaignPage.getOperatorFilterOptions();
        String option = offered.stream().filter(o -> o.equalsIgnoreCase(operator)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Operator '" + operator + "' not offered: " + offered));
        ExtentReportManager.logStep("Apply Operator filter: " + option + " (offered: " + offered + ")");
        campaignPage.applyOperatorFilter(option);
        return option;
    }

    // ==================== Setup form ====================

    /**
     * Reads the Templates list (name, assistant, review status) for the template check of TC_12 - done before the
     * form is opened, since leaving the form would lose it - then goes back to Campaign.
     */
    public void snapshotTemplateList() {
        ExtentReportManager.logStep("Read the Templates list (review status per template) for the template check");
        TemplatesPage templatesPage = new TemplatesPage(driver);
        templatesPage.navigateToTemplates();
        templateSnapshot = new LinkedHashMap<>();
        for (TemplateRow row : templatesPage.getRows()) {
            templateSnapshot.put(row.name().toLowerCase(), row);
        }
        ExtentReportManager.logInfo("Templates listed: " + templateSnapshot.values().stream()
                .map(r -> r.name() + " (" + r.status() + ", " + r.assistant() + ")").toList());
        backToCampaignList();
    }

    /** From the list: Setup Campaign -> "Setup Campaign" form. */
    public String openSetupCampaign() {
        ExtentReportManager.logStep("Open Setup Campaign");
        if (!campaignPage.isOnCampaignList()) {
            backToCampaignList();
        }
        campaignPage.clickSetupCampaign();
        return campaignPage.waitForFormHeader(CampaignPageLocators.SETUP_PAGE_HEADER);
    }

    /** Random five-digit name not generated before in this run and not listed in the campaign list. */
    public String generateUniqueCampaignName() {
        String name;
        do {
            name = TestUtil.getRandomDigits(NAME_DIGITS);
        } while (knownCampaignNames.contains(name) || !generatedNames.add(name));
        return name;
    }

    /**
     * Name field checks: empty -> "required" message; an existing campaign's name -> rejected (the server check
     * marks the field invalid with "This campaign name already exists."); then a generated unique five-digit name,
     * replaced by another one if the server reports it as taken.
     */
    public NameValidation validateCampaignNameRules(String existingName) {
        ExtentReportManager.logStep("Validate Campaign Name field");
        campaignPage.enterCampaignName("1");
        campaignPage.clearCampaignName();
        List<String> required = campaignPage.waitForCampaignNameErrors(Duration.ofSeconds(5));

        boolean duplicateRejected = false;
        List<String> duplicateMessages = List.of();
        if (existingName != null) {
            campaignPage.enterCampaignName(existingName);
            duplicateMessages = campaignPage.waitForCampaignNameErrors(Duration.ofSeconds(10));
            duplicateRejected = campaignPage.isCampaignNameInvalid();
            ExtentReportManager.logInfo("Existing name '" + existingName + "': invalid=" + duplicateRejected
                    + ", messages " + duplicateMessages);
        }

        String name = generateUniqueCampaignName();
        List<String> errors = List.of();
        for (int attempt = 1; attempt <= 5; attempt++) {
            campaignPage.enterCampaignName(name);
            errors = campaignPage.waitForCampaignNameErrors(Duration.ofSeconds(8));
            if (!campaignPage.isCampaignNameInvalid() && errors.isEmpty()) {
                break;
            }
            ExtentReportManager.logWarning("Name '" + name + "' not accepted " + errors + " - generating another");
            knownCampaignNames.add(name);
            name = generateUniqueCampaignName();
        }
        boolean accepted = name.equals(campaignPage.getCampaignNameValue()) && !campaignPage.isCampaignNameInvalid()
                && errors.isEmpty();
        return new NameValidation(name, required, existingName, duplicateRejected, duplicateMessages, accepted, errors);
    }

    /**
     * Picks the campaign category and an assistant: {@link #CATEGORY_PREFERENCE} in order, then any other
     * category; the first one whose Assistants dropdown offers an assistant is used.
     *
     * @return the selection, or null when no category offers an assistant
     */
    public CategorySelection selectCategoryAndAssistant() {
        List<String> offered = campaignPage.getCategoryOptions();
        List<String> order = new ArrayList<>();
        for (String preferred : CATEGORY_PREFERENCE) {
            offered.stream().filter(o -> o.equalsIgnoreCase(preferred)).findFirst().ifPresent(order::add);
        }
        offered.stream().filter(o -> !order.contains(o)).forEach(order::add);

        List<String> withoutAssistant = new ArrayList<>();
        for (String category : order) {
            ExtentReportManager.logStep("Select Campaign Category: " + category);
            campaignPage.selectCategory(category);
            List<String> assistants = campaignPage.getAssistantOptions();
            if (assistants.isEmpty()) {
                ExtentReportManager.logInfo("No assistant available for category '" + category + "' - trying the next one");
                withoutAssistant.add(category);
                continue;
            }
            String assistant = assistants.get(0);
            campaignPage.selectAssistant(assistant);
            ExtentReportManager.logPass("Category '" + category + "' with assistant '" + assistant + "' (offered "
                    + assistants + ")");
            selection = new CategorySelection(category, assistant, withoutAssistant);
            return selection;
        }
        ExtentReportManager.logWarning("No campaign category offers an assistant (tried " + order + ")");
        return null;
    }

    // ==================== Contacts ====================

    /** Path of the contacts CSV from rcs.campaign.contacts.csv (relative to the project folder by default). */
    public static File contactsCsvFile() {
        return new File(setting("rcs.campaign.contacts.csv", DEFAULT_CONTACTS_CSV)).getAbsoluteFile();
    }

    /**
     * Reads the contacts CSV: its columns, the mobile number column (header containing "mobile", else the column
     * holding the most valid numbers) and the numbers the app accepts (12 digits starting with 91).
     * Problems (missing / empty file, no mobile column, no valid number) are returned, not thrown.
     */
    public ContactsCsv readContactsCsv() {
        File file = contactsCsvFile();
        if (!file.isFile()) {
            return contactsCsv = new ContactsCsv(file, List.of(), null, 0, 0, 0, List.of(), "File not found: " + file);
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8).stream().filter(l -> !l.isBlank()).toList();
        } catch (IOException e) {
            return contactsCsv = new ContactsCsv(file, List.of(), null, 0, 0, 0, List.of(), "Not readable: " + e.getMessage());
        }
        if (lines.isEmpty()) {
            return contactsCsv = new ContactsCsv(file, List.of(), null, 0, 0, 0, List.of(), "The file is empty");
        }
        List<String> headers = splitCsvLine(lines.get(0).replace("﻿", ""));
        List<List<String>> rows = lines.stream().skip(1).map(RCSCampaignTestHelper::splitCsvLine).toList();
        if (rows.isEmpty()) {
            return contactsCsv = new ContactsCsv(file, headers, null, 0, 0, 0, List.of(), "No data rows under the header");
        }

        int mobile = -1;
        for (int i = 0; i < headers.size(); i++) {
            if (headers.get(i).toLowerCase().contains("mobile")) {
                mobile = i;
                break;
            }
        }
        if (mobile < 0) {
            int best = 0;
            for (int i = 0; i < headers.size(); i++) {
                final int col = i;
                int valid = (int) rows.stream().filter(r -> col < r.size() && isValidMobile(r.get(col))).count();
                if (valid > best) {
                    best = valid;
                    mobile = i;
                }
            }
        }
        if (mobile < 0) {
            return contactsCsv = new ContactsCsv(file, headers, null, rows.size(), 0, 0, List.of(),
                    "No mobile number column in " + headers);
        }
        int valid = 0;
        Set<String> unique = new LinkedHashSet<>();
        List<String> invalid = new ArrayList<>();
        for (List<String> row : rows) {
            String value = mobile < row.size() ? row.get(mobile).replaceAll("\\s+", "") : "";
            if (isValidMobile(value)) {
                valid++;
                unique.add(value);
            } else {
                invalid.add(maskNumber(value));
            }
        }
        String problem = valid == 0 ? "No valid mobile number (12 digits starting with 91) in column '"
                + headers.get(mobile) + "'" : null;
        return contactsCsv = new ContactsCsv(file, headers, headers.get(mobile), rows.size(), valid, unique.size(),
                invalid, problem);
    }

    /**
     * Import Contacts with the CSV: the mobile number column is chosen from the columns the Preview offers (the
     * one matching the CSV's mobile header), then the Preview is closed. An error toast (e.g. "Invalid Header")
     * is returned in the result, and any dialog left open is closed.
     */
    public ImportResult importContacts() {
        ContactsCsv csv = contactsCsv != null ? contactsCsv : readContactsCsv();
        ExtentReportManager.logStep("Import Contacts: " + csv.file().getName());
        List<String> offered = campaignPage.importContacts(csv.file());
        String wanted = normalize(csv.mobileHeader());
        String column = offered.stream().filter(o -> normalize(o).equals(wanted)).findFirst()
                .or(() -> offered.stream().filter(o -> o.toLowerCase().contains("mobile")).findFirst())
                .orElse(offered.isEmpty() ? "" : offered.get(0));
        ExtentReportManager.logInfo("Columns offered for the mobile number: " + offered + " - choosing '" + column + "'");
        String error = column.isEmpty() ? "No column offered" : campaignPage.selectMobileColumnAndClose(column);
        if (!error.isEmpty()) {
            campaignPage.closeOpenModals();
        }
        importResult = new ImportResult(offered, column, error, campaignPage.getUploadSummary());
        ExtentReportManager.logInfo("Upload summary: " + importResult.summary());
        return importResult;
    }

    // ==================== Template ====================

    /** Choose Template: opens the drawer and returns the templates it offers. */
    public List<DrawerTemplate> openTemplateDrawer() {
        ExtentReportManager.logStep("Choose Template: templates offered for " + (selection != null
                ? selection.assistantOption() : "the selected assistant"));
        List<DrawerTemplate> offered = campaignPage.openTemplateDrawer();
        ExtentReportManager.logInfo("Templates offered: " + offered);
        return offered;
    }

    /**
     * Checks each offered template against the Templates list read before the form: it must be approved and
     * belong to the selected assistant.
     */
    public TemplateCheck checkOfferedTemplates(List<DrawerTemplate> offered) {
        List<String> notApproved = new ArrayList<>();
        List<String> otherAssistant = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        Map<String, TemplateRow> snapshot = templateSnapshot != null ? templateSnapshot : Map.of();
        for (DrawerTemplate template : offered) {
            TemplateRow row = snapshot.get(template.name().toLowerCase());
            if (row == null) {
                unknown.add(template.name());
                continue;
            }
            if (!APPROVED_TEMPLATE_STATUSES.contains(row.status().trim().toLowerCase())) {
                notApproved.add(template.name() + " (" + row.status() + ")");
            }
            if (selection != null && !row.assistant().toLowerCase().contains(selection.assistantName().toLowerCase())) {
                otherAssistant.add(template.name() + " (" + row.assistant() + ")");
            }
        }
        if (selection != null) {
            List<String> approvedNotOffered = snapshot.values().stream()
                    .filter(r -> APPROVED_TEMPLATE_STATUSES.contains(r.status().trim().toLowerCase()))
                    .filter(r -> r.assistant().toLowerCase().contains(selection.assistantName().toLowerCase()))
                    .map(TemplateRow::name)
                    .filter(n -> offered.stream().noneMatch(t -> t.name().equalsIgnoreCase(n))).toList();
            if (!approvedNotOffered.isEmpty()) {
                ExtentReportManager.logInfo("Approved templates of the assistant not offered: " + approvedNotOffered);
            }
        }
        return new TemplateCheck(offered, notApproved, otherAssistant, unknown);
    }

    /**
     * Picks an approved template from the open drawer: the first of a supported type (Plain Text, Rich Text,
     * Rich Card, Rich Card Carousel).
     *
     * @return the template chosen, or null when the drawer offers none (the drawer is closed)
     */
    public DrawerTemplate chooseApprovedTemplate(List<DrawerTemplate> offered) {
        DrawerTemplate template = offered.stream()
                .filter(t -> SUPPORTED_TEMPLATE_TYPES.contains(t.type().trim().toUpperCase().replace(' ', '_')))
                .findFirst().orElse(null);
        if (template == null) {
            campaignPage.closeTemplateDrawer();
            return null;
        }
        ExtentReportManager.logStep("Choose template: " + template.name() + " (" + template.type() + ")");
        campaignPage.chooseTemplate(template.name());
        chosenTemplate = template;
        return template;
    }

    /** "PLAIN_TEXT" -> "Plain Text". */
    public static String displayType(String type) {
        StringBuilder text = new StringBuilder();
        for (String word : type.trim().toLowerCase().split("[_\\s]+")) {
            if (!word.isEmpty()) {
                text.append(text.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return text.toString();
    }

    /**
     * Maps every template variable to a sheet column (other than the mobile number column), in order; a static
     * text is used when the sheet offers no column.
     *
     * @return the values mapped, in variable order
     */
    public List<String> mapTemplateVariables() {
        List<String> mapped = new ArrayList<>();
        int count = campaignPage.getVariableCount();
        for (int i = 1; i <= count; i++) {
            List<String> options = campaignPage.getVariableSheetOptions(i);
            String mobile = importResult != null ? normalize(importResult.columnChosen()) : "";
            List<String> usable = options.stream().filter(o -> !normalize(o).equals(mobile)).toList();
            if (usable.isEmpty()) {
                campaignPage.setVariableStaticText(i, "Auto" + i);
            } else {
                campaignPage.selectVariableSheetColumn(i, usable.get((i - 1) % usable.size()));
            }
            mapped.add(campaignPage.getVariableValue(i));
            ExtentReportManager.logInfo("Variable " + i + " -> " + mapped.get(i - 1) + " (sheet columns " + options + ")");
        }
        return mapped;
    }

    // ==================== Form values ====================

    /** Reads what the Setup / Edit / Clone form shows. */
    public CampaignForm readForm() {
        UploadSummary summary = campaignPage.getUploadSummary();
        List<String> variables = new ArrayList<>();
        for (int i = 1; i <= campaignPage.getVariableCount(); i++) {
            variables.add(campaignPage.getVariableValue(i));
        }
        return new CampaignForm(campaignPage.getCampaignNameValue(), campaignPage.getSelectedCategory(),
                campaignPage.getSelectedAssistant(), summary.fileName(), summary.mobileColumn(), summary.valid(),
                campaignPage.getSelectedTemplateName(), variables,
                campaignPage.isToggleOn(CampaignPageLocators.TOGGLE_CAPABILITY_CHECK));
    }

    /** Values of {@code actual} that differ from {@code expected} ("field: expected vs actual"). */
    public static List<String> formDifferences(CampaignForm expected, CampaignForm actual, boolean compareName) {
        List<String> diffs = new ArrayList<>();
        if (compareName) {
            diff(diffs, "Campaign Name", expected.name(), actual.name());
        }
        diff(diffs, "Category", expected.category(), actual.category());
        diff(diffs, "Assistant", expected.assistant(), actual.assistant());
        diff(diffs, "Uploaded File", expected.fileName(), actual.fileName());
        diff(diffs, "Mobile Column", expected.mobileColumn(), actual.mobileColumn());
        diff(diffs, "Valid Records", String.valueOf(expected.validRecords()), String.valueOf(actual.validRecords()));
        diff(diffs, "Template", expected.template(), actual.template());
        diff(diffs, "Variables", String.valueOf(expected.variables()), String.valueOf(actual.variables()));
        diff(diffs, "Check RCS Capability", String.valueOf(expected.capabilityCheck()),
                String.valueOf(actual.capabilityCheck()));
        return diffs;
    }

    private static void diff(List<String> diffs, String field, String expected, String actual) {
        if (!Objects.toString(expected, "").trim().equalsIgnoreCase(Objects.toString(actual, "").trim())) {
            diffs.add(field + ": expected '" + expected + "' but was '" + actual + "'");
        }
    }

    // ==================== After Save Draft / Send ====================

    /** Searches the campaign in the list and returns its row (null when not listed). */
    public CampaignRow findInList(String name) {
        if (!campaignPage.isOnCampaignList()) {
            backToCampaignList();
        }
        campaignPage.search(name);
        knownCampaignNames.add(name);
        return campaignPage.findRow(name);
    }

    /** From the list: row menu -> Edit -> "Edit Campaign" (form loaded). */
    public void openEdit(String name) {
        ExtentReportManager.logStep("Open Edit for campaign " + name);
        campaignPage.clickRowMenuItem(name, "Edit");
        campaignPage.waitForFormHeader(CampaignPageLocators.EDIT_PAGE_HEADER);
    }

    /**
     * Clicks the toolbar Refresh until the campaign shows a final status (Failed / Completed), at most
     * rcs.campaign.status.max.refreshes times (default 10), every rcs.campaign.status.poll.seconds (default 5).
     * The page itself is not reloaded; the search stays on the campaign. Every attempt is logged.
     */
    public StatusPoll pollUntilFinalStatus(String name) {
        int maxRefreshes = Integer.parseInt(setting("rcs.campaign.status.max.refreshes", "10"));
        Duration interval = Duration.ofSeconds(Long.parseLong(setting("rcs.campaign.status.poll.seconds", "5")));
        if (!name.equals(campaignPage.getSearchText())) {
            campaignPage.search(name);
        }
        List<String> seen = new ArrayList<>();
        final int[] refreshes = { 0 };
        final String[] status = { statusOf(name) };
        seen.add(status[0]);
        ExtentReportManager.logInfo("Status of " + name + " before polling: " + status[0]);
        if (!isFinal(status[0])) {
            try {
                new FluentWait<>(campaignPage)
                        .withTimeout(interval.plusSeconds(60).multipliedBy(maxRefreshes))
                        .pollingEvery(interval)
                        .until(page -> {
                            refreshes[0]++;
                            page.clickRefresh();
                            status[0] = statusOf(name);
                            seen.add(status[0]);
                            ExtentReportManager.logInfo("Refresh " + refreshes[0] + "/" + maxRefreshes + ": " + name
                                    + " is '" + status[0] + "'");
                            return isFinal(status[0]) || refreshes[0] >= maxRefreshes;
                        });
            } catch (org.openqa.selenium.TimeoutException e) {
                ExtentReportManager.logWarning("Status polling timed out after " + refreshes[0] + " refreshes");
            }
        }
        return new StatusPoll(seen, refreshes[0], status[0]);
    }

    private String statusOf(String name) {
        CampaignRow row = campaignPage.findRow(name);
        return row == null ? "(not listed)" : row.status();
    }

    public static boolean isFinal(String status) {
        return status != null && FINAL_STATUSES.contains(status.trim().toLowerCase());
    }

    public static boolean isSentStatus(String status) {
        return status != null && SENT_STATUSES.contains(status.trim().toLowerCase());
    }

    // ==================== Date range ====================

    /**
     * Selects "Last 7 Days" on a fresh list (side menu, no reload) and checks each row's Start Time against the
     * range, in the browser's time zone (the app shows dates in it); the range covers whole days, both ends
     * included. Start Time is the only date column: drafts show "N/A" (no start) and are reported separately;
     * a start before the range is an error, a start after it a scheduled campaign.
     */
    public DateFilterResult filterLast7Days() {
        backToCampaignList();
        ExtentReportManager.logStep("Apply date range: Last 7 Days");
        campaignPage.selectDateRange("Last 7 Days");
        ZoneId zone = browserZone();
        LocalDate today = LocalDate.now(zone);
        LocalDate[] shown = campaignPage.getSelectedDateRange();
        LocalDate from = shown != null ? shown[0] : today.minusDays(6);
        LocalDate to = shown != null ? shown[1] : today;

        List<CampaignRow> rows = campaignPage.getRows();
        List<String> before = new ArrayList<>();
        List<String> after = new ArrayList<>();
        List<String> noStart = new ArrayList<>();
        for (CampaignRow row : rows) {
            LocalDateTime start = CampaignPage.parseListTime(row.startTime());
            if (start == null) {
                noStart.add(row.name() + " (" + row.status() + ", start '" + row.startTime() + "')");
            } else if (start.isBefore(from.atStartOfDay())) {
                before.add(row.name() + " = " + row.startTime());
            } else if (!start.isBefore(to.plusDays(1).atStartOfDay())) {
                after.add(row.name() + " = " + row.startTime());
            }
        }
        ExtentReportManager.logInfo("Range shown: " + campaignPage.getDateRangeText() + " | time zone " + zone
                + " | rows " + rows.size() + " | without start time " + noStart + " | starting after the range " + after);
        return new DateFilterResult(zone.getId(), today, shown != null ? shown[0] : null,
                shown != null ? shown[1] : null, rows, before, after, noStart);
    }

    // ==================== View / Export ====================

    /** Searches the campaign, opens its View (row menu) and returns its row as listed. */
    public CampaignRow openView(String name) {
        CampaignRow row = findInList(name);
        if (row == null) {
            backToCampaignList();
            row = findInList(name);
        }
        if (row == null) {
            return null;
        }
        ExtentReportManager.logStep("View campaign " + name);
        campaignPage.clickRowMenuItem(name, "View");
        campaignPage.waitForViewPage();
        return row;
    }

    // ==================== Clone ====================

    /**
     * Clones a Completed campaign: the given one when it is Completed, else the first Completed one listed. Never
     * clones any other status. On the clone form: the name must start empty; the original name must be rejected;
     * then a new unique five-digit name is entered, the copied values read and the clone sent.
     *
     * @return the result, or null when no Completed campaign is listed
     */
    public CloneResult cloneCompletedCampaign(String preferredName) {
        backToCampaignList();
        CampaignRow source = null;
        if (preferredName != null) {
            CampaignRow row = findInList(preferredName);
            if (row != null && "completed".equalsIgnoreCase(row.status())) {
                source = row;
            }
            campaignPage.clearSearch();
        }
        if (source == null) {
            source = campaignPage.getRows().stream().filter(r -> "completed".equalsIgnoreCase(r.status()))
                    .findFirst().orElse(null);
        }
        if (source == null) {
            return null;
        }
        if (!"completed".equalsIgnoreCase(source.status())) {
            throw new IllegalStateException("Refusing to clone a campaign that is not Completed: " + source);
        }
        campaignPage.search(source.name());
        ExtentReportManager.logStep("Clone Completed campaign " + source.name());
        campaignPage.clickRowMenuItem(source.name(), "Clone");
        campaignPage.waitForFormHeader(CampaignPageLocators.CLONE_PAGE_HEADER);
        boolean nameEmpty = campaignPage.getCampaignNameValue().isEmpty();

        campaignPage.enterCampaignName(source.name());
        List<String> duplicateMessages = campaignPage.waitForCampaignNameErrors(Duration.ofSeconds(10));
        boolean duplicateRejected = campaignPage.isCampaignNameInvalid();
        boolean sendDisabled = !campaignPage.isSendEnabled();
        ExtentReportManager.logInfo("Original name on the clone: invalid=" + duplicateRejected + ", Send disabled="
                + sendDisabled + ", messages " + duplicateMessages);

        String newName = generateUniqueCampaignName();
        for (int attempt = 1; attempt <= 5; attempt++) {
            campaignPage.enterCampaignName(newName);
            List<String> errors = campaignPage.waitForCampaignNameErrors(Duration.ofSeconds(8));
            if (!campaignPage.isCampaignNameInvalid() && errors.isEmpty()) {
                break;
            }
            knownCampaignNames.add(newName);
            newName = generateUniqueCampaignName();
        }
        CampaignForm form = readForm();
        ExtentReportManager.logInfo("Clone form: " + form);
        if (newName.equals(source.name())) {
            throw new IllegalStateException("The clone would reuse the original name " + source.name());
        }

        ActionResult send = null;
        CampaignRow listed = null;
        if (campaignPage.isSendEnabled()) {
            ExtentReportManager.logStep("Send cloned campaign " + newName);
            send = campaignPage.send();
            if (send.success()) {
                listed = findInList(newName);
            }
        }
        return new CloneResult(source, newName, nameEmpty, duplicateRejected, duplicateMessages, sendDisabled, form,
                send, listed);
    }

    // ==================== Shared ====================

    private static String setting(String key, String defaultValue) {
        String value = ConfigReader.get(key);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private ZoneId browserZone() {
        try {
            String zone = campaignPage.getBrowserTimeZone();
            return zone.isEmpty() ? ZoneId.systemDefault() : ZoneId.of(zone);
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    /** 12 digits starting with 91 (what the app accepts). */
    public static boolean isValidMobile(String value) {
        return value != null && value.replaceAll("\\s+", "").matches("91\\d{10}");
    }

    /** Masks a number for logs: first 4 and last 2 digits kept (e.g. 9179XXXXXX91). */
    public static String maskNumber(String value) {
        String v = value == null ? "" : value.trim();
        if (v.length() <= 6) {
            return "X".repeat(v.length());
        }
        return v.substring(0, 4) + "X".repeat(v.length() - 6) + v.substring(v.length() - 2);
    }

    // Lowercase without spaces: "var  2" and "Var 2" match
    private static String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s+", "").toLowerCase();
    }

    /** Splits one CSV line (commas inside double quotes kept), each value trimmed and unquoted. */
    static List<String> splitCsvLine(String line) {
        List<String> values = new ArrayList<>();
        for (String part : line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1)) {
            String value = part.trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1).replace("\"\"", "\"");
            }
            values.add(value.replaceAll("\\s+", " ").trim());
        }
        return values;
    }

    public CampaignPage getCampaignPage() {
        return campaignPage;
    }

    public RCSAssistantTestHelper getPortalHelper() {
        return portalHelper;
    }

    public CategorySelection getSelection() {
        return selection;
    }

    public ContactsCsv getContactsCsv() {
        return contactsCsv;
    }

    public ImportResult getImportResult() {
        return importResult;
    }

    public DrawerTemplate getChosenTemplate() {
        return chosenTemplate;
    }
}
