package locators.rcs;

import org.openqa.selenium.By;

/**
 * Locators for the RCS portal Campaign module: campaign list (search, download, filters, date range, row menu),
 * Setup / Edit / Clone Campaign form (contacts import, template drawer, variables, toggles), Campaign Overview
 * (View) and the "Create New Report" page opened by Export Campaign Report.
 */
public class CampaignPageLocators {

    // ==================== Navigation ====================

    public static final By CAMPAIGN_MENU = By.xpath("//span[normalize-space()='Campaign']");
    public static final By LIST_PAGE_HEADER = By.xpath("//h5[normalize-space()='Campaigns']");
    public static final By SETUP_CAMPAIGN_BUTTON = By.xpath("//button[contains(normalize-space(),'Setup Campaign')]");

    // ==================== List ====================

    // Header cells carry the column id as class "cdk-column-<id>"
    public static final By TABLE_HEADER_CELLS = By.cssSelector("th[class*='cdk-column-']");
    public static final By TABLE_ROWS = By.cssSelector("mat-row");
    public static final By SEARCH_BOX = By.cssSelector("input[type='search'][placeholder*='Campaign']");
    public static final By REFRESH_BUTTON = By.xpath("//button[.//em[contains(@class,'bi-arrow-repeat')]]");
    public static final By DOWNLOAD_BUTTON = By.xpath("//button[.//em[contains(@class,'bi-download')]]");

    // Column ids (td / th class "cdk-column-<id>")
    public static final String COL_NAME = "campaign_name";
    public static final String COL_STATUS = "status";
    public static final String COL_ASSISTANT = "assistant_name";
    public static final String COL_CATEGORY = "category";
    public static final String COL_OPERATOR = "operator";
    public static final String COL_CAMPAIGN_TYPE = "campaign_type";
    public static final String COL_TEMPLATE = "template";
    public static final String COL_TAGS = "tags";
    public static final String COL_START_TIME = "start_time";
    public static final String COL_END_TIME = "end_time";

    /** Cell of the given column inside a row (search relative to a mat-row element). */
    public static By cell(String columnId) {
        return By.cssSelector("td.cdk-column-" + columnId);
    }

    /** Cells of the given column for every listed row. */
    public static By columnCells(String columnId) {
        return By.cssSelector("mat-row td.cdk-column-" + columnId);
    }

    // Row menu: three dots in the name cell, items in a mat-menu panel (Completed: View / Clone, Draft: Edit)
    public static final By ROW_MENU_BUTTON = By.cssSelector("td.cdk-column-campaign_name button[aria-label='More actions']");
    public static final By OPEN_ROW_MENU_ITEMS = By.cssSelector(".mat-mdc-menu-panel button");

    public static By openRowMenuItem(String item) {
        return By.xpath("//div[contains(@class,'mat-mdc-menu-panel')]//button[normalize-space()='" + item + "']");
    }

    // ==================== Filters ====================

    public static final By FILTERS_BUTTON = By.id("filtersDropdown");
    public static final By OPEN_FILTER_PANEL = By.cssSelector("[aria-labelledby='filtersDropdown'].show");
    public static final By FILTER_OPERATOR_SELECT = By
            .cssSelector("[aria-labelledby='filtersDropdown'] ng-select[formcontrolname='bsp_name']");
    public static final By FILTER_APPLY_BUTTON = By
            .xpath("//*[@aria-labelledby='filtersDropdown']//button[normalize-space()='Apply']");
    public static final By APPLIED_FILTER_CHIPS = By.cssSelector("div.bg-chip");
    public static final By CLEAR_ALL_FILTERS = By.xpath("//button[normalize-space()='Clear All']");

    // ==================== Date range ====================

    public static final By DATE_RANGE_INPUT = By.cssSelector("input[name='datePickerInput']");

    public static By dateRangeOption(String option) {
        return By.xpath("//li[contains(@class,'list-group-item')][normalize-space()='" + option + "']");
    }

    // ==================== Setup / Edit / Clone form ====================

    public static final By SETUP_PAGE_HEADER = By.xpath("//h5[normalize-space()='Setup Campaign']");
    public static final By EDIT_PAGE_HEADER = By.xpath("//h5[normalize-space()='Edit Campaign']");
    public static final By CLONE_PAGE_HEADER = By.xpath("//h5[normalize-space()='Clone Campaign']");

    public static final By CAMPAIGN_NAME_INPUT = By.id("campaign_name");
    public static final By CATEGORY_SELECT = By.cssSelector("ng-select#campaign_category");
    public static final By ASSISTANTS_SELECT = By.cssSelector("ng-select#assistants");
    public static final By VISIBLE_FIELD_ERRORS = By.cssSelector("div.invalid-feedback");

    public static final By OPEN_DROPDOWN_ALL_OPTIONS = By.xpath("//ng-dropdown-panel//div[contains(@class,'ng-option')]");
    public static final By OPEN_DROPDOWN_OPTIONS = AssistantsPageLocators.OPEN_DROPDOWN_OPTIONS;

    // Contacts import: modal with a file input -> confirmation -> Preview (pick the mobile number column) -> Close
    public static final By IMPORT_CONTACTS_BUTTON = By.xpath("//button[contains(normalize-space(),'Import Contacts')]");
    public static final By CONTACTS_FILE_INPUT = By.cssSelector("input#fileInput");
    public static final By MODAL_PROCEED_BUTTON = By.xpath("//ngb-modal-window//button[normalize-space()='Proceed']");
    public static final By PREVIEW_HEADER_SELECT = By.cssSelector("ng-select#selected_header");
    public static final By PREVIEW_CLOSE_BUTTON = By.xpath("//ngb-modal-window//button[normalize-space()='Close']");
    public static final By MODALS = By.cssSelector("ngb-modal-window");

    // Upload summary shown in the form once a file is imported
    public static final By UPLOADED_FILE_NAME = By.cssSelector(".uploaded-file-container.file-name");
    public static final By VALID_RECORDS = By.cssSelector("app-file-count-summary .final-number");
    public static final By SUMMARY_STAT_BOXES = By.cssSelector("app-file-count-summary .stat-box");
    public static final By SELECTED_MOBILE_COLUMN = By.cssSelector(".selected-column-value");

    // Template: "Choose Template" opens a side drawer listing the templates that can be used
    public static final By CHOOSE_TEMPLATE_BUTTON = By.xpath("//button[normalize-space()='Choose Template']");
    public static final By TEMPLATE_NAME_INPUT = By.cssSelector("input[formcontrolname='templateName']");
    public static final By OPEN_TEMPLATE_DRAWER = By.cssSelector("div.side-drawer.open");
    public static final By TEMPLATE_DRAWER_ROWS = By.cssSelector("div.side-drawer.open table tbody tr");
    public static final By TEMPLATE_DRAWER_CLOSE = By.cssSelector("div.side-drawer.open .drawer-header button");

    // Template variables: one row per {{n}}, mapped to a sheet column or a static text
    public static final By VARIABLE_ROWS = By.cssSelector("div.variable-input-group");
    public static final By VARIABLE_SHEET_SELECT = By.cssSelector("ng-select[formcontrolname='value']");
    public static final By VARIABLE_STATIC_INPUT = By.cssSelector("input[formcontrolname='static_value']");

    /** Toggle button (aria-checked) of a mat-slide-toggle by its formcontrolname. */
    public static By toggleButton(String formControlName) {
        return By.cssSelector("mat-slide-toggle[formcontrolname='" + formControlName + "'] button");
    }

    public static final String TOGGLE_CAPABILITY_CHECK = "is_capability_check_enabled";
    // "Enable Capability Check?" dialog shown when the toggle is switched on
    public static final By CAPABILITY_CONFIRM_BUTTON = By.xpath("//ngb-modal-window//button[contains(normalize-space(),'Proceed')]");

    public static final By SAVE_DRAFT_BUTTON = By.xpath("//button[normalize-space()='Save Draft']");
    public static final By SEND_BUTTON = By.xpath("//button[@type='submit'][contains(normalize-space(),'Send')]");
    public static final By CANCEL_BUTTON = By.xpath("//button[normalize-space()='Cancel']");

    // Optional confirmation after Send (none seen on staging; handled when one appears)
    public static final By MODAL_CONFIRM_BUTTONS = By.xpath("//ngb-modal-window//button[normalize-space()='Proceed'"
            + " or normalize-space()='Confirm' or normalize-space()='Yes' or normalize-space()='Send'"
            + " or contains(normalize-space(),'Ok')]");

    public static final By TOASTS = By.cssSelector(".alert-wrapper .alert");
    public static final By ERROR_TOASTS = By.cssSelector(".alert-wrapper .alert.alert-error");

    // ==================== View (Campaign Overview) ====================

    public static final By VIEW_PAGE_HEADER = By.xpath("//h5[normalize-space()='Campaign Overview']");
    public static final By VIEW_INFO_FIELDS = By.cssSelector("div.info-field");
    public static final By VIEW_ANALYTICS_CARDS = By.cssSelector("app-analytics-card .stats_item");
    public static final By EXPORT_REPORT_BUTTON = By.xpath("//button[contains(normalize-space(),'Export Campaign Report')]");

    // ==================== Create New Report (from Export Campaign Report) ====================

    public static final By REPORT_PAGE_HEADER = By.xpath("//span[contains(@class,'h5')][normalize-space()='Create New Report']");
    public static final By REPORT_NAME_INPUT = By.cssSelector("input[formcontrolname='report_name']");
    public static final By REPORT_CAMPAIGN_CHIPS = By.cssSelector("mat-chip");

    /** ng-select of the report form by formcontrolname (report_type, category, bsp_name). */
    public static By reportSelect(String formControlName) {
        return By.cssSelector("ng-select[formcontrolname='" + formControlName + "']");
    }
}
