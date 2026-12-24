package locators.rcs;

import org.openqa.selenium.By;

/**
 * Locators of the RCS portal Reports page (route /rcs/cst/&lt;id&gt;/reports): side menu entry, the three tabs (Reports
 * Logs, Report Templates, Summary Reports), the Reports Logs listing and the Create New Report form
 * (/reports/create-new-report). Used by pages.rcs.RCSReportsPage.
 */
public final class RCSReportsLocators {

    private RCSReportsLocators() {
    }

    // ==================== Side menu / page ====================

    public static final By REPORTS_MENU = By.xpath("//li[contains(@class,'nav-link')][.//span[normalize-space()='Reports']]");
    public static final By REPORTS_MENU_ACTIVE = By.xpath("//li[contains(@class,'nav-link') and contains(@class,'active')]"
            + "[.//span[normalize-space()='Reports']]");
    public static final By PAGE = By.cssSelector("app-cst-reports-list");
    public static final By HEADING = By.cssSelector("app-cst-reports-list .top_header_options h5");
    public static final By TABS = By.cssSelector("app-cst-reports-list div[role='tab']");

    /** A tab of the Reports page by its label. */
    public static By tab(String label) {
        return By.xpath("//app-cst-reports-list//div[@role='tab'][.//span[normalize-space()=" + xpathLiteral(label) + "]]");
    }

    // ==================== Active tab content ====================

    public static final By ACTIVE_TAB_BODY = By.cssSelector("app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active");
    public static final By ACTIVE_HEADER_CELLS = By.cssSelector("app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active th");
    public static final By ACTIVE_ROWS = By.cssSelector("app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active tr.mat-mdc-row,"
            + " app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active mat-row");
    /** Empty-state message of a listing (not an error). */
    public static final By ACTIVE_NO_RESULTS = By.xpath("//app-cst-reports-list//mat-tab-body[contains(@class,'mat-mdc-tab-body-active')]"
            + "//h3[normalize-space()='No Results Found']");
    public static final By ACTIVE_SEARCH = By.cssSelector("app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active input[type='search']");
    public static final By ACTIVE_DATE_INPUT = By.cssSelector("app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active"
            + " input[name='datePickerInput']");

    // ==================== Reports Logs ====================

    public static final By LOGS_COMPONENT = By.cssSelector("app-cst-reports-list-logs");
    public static final By TEMPLATES_COMPONENT = By.cssSelector("app-cst-reports-list-templates");
    public static final By SUMMARY_COMPONENT = By.cssSelector("app-cst-reports-list-summary-reports");
    public static final By CREATE_NEW_REPORT = By.xpath("//app-cst-reports-list-logs//button[.//span[normalize-space()='Create New Report']]");
    public static final By LOGS_REFRESH = By.xpath("//app-cst-reports-list-logs//em[contains(@class,'bi-arrow-repeat')]/ancestor::button[1]");
    /** Download icon of a row (relative to the row; it sits in the Report Name cell). */
    public static final By ROW_DOWNLOAD = By.xpath(".//td[contains(@class,'cdk-column-report_name')]"
            + "//em[contains(@class,'bi-download')]/ancestor::button[1]");

    /** Cell of a listing row by its column id (cdk-column-&lt;id&gt;), relative to the row. */
    public static By cell(String column) {
        return By.cssSelector(".cdk-column-" + column);
    }

    // ==================== Create New Report ====================

    public static final By CREATE_PAGE = By.cssSelector("app-cst-create-new-report");
    public static final By CREATE_HEADING = By.cssSelector("app-cst-create-new-report span.h5");
    public static final By REPORT_NAME = By.cssSelector("app-cst-create-new-report input[name='newReportName']");
    public static final By CREATE_DATE_INPUT = By.cssSelector("app-cst-create-new-report input[name='datePickerInput']");
    public static final By REPORT_TYPE = By.cssSelector("app-cst-create-new-report ng-select[formcontrolname='report_type']");
    public static final By CATEGORY = By.cssSelector("app-cst-create-new-report ng-select[formcontrolname='category']");
    public static final By OPERATOR = By.cssSelector("app-cst-create-new-report ng-select[formcontrolname='bsp_name']");
    public static final By OPEN_OPTIONS = By.cssSelector("ng-dropdown-panel .ng-option");
    public static final By DROPDOWN_PANEL = By.cssSelector("ng-dropdown-panel");
    public static final By CAMPAIGN_LIST_LABEL = By.xpath("//app-cst-create-new-report//small[normalize-space()='Campaign List*']");
    public static final By CAMPAIGN_ADD = By.xpath("//app-cst-create-new-report//small[normalize-space()='Campaign List*']"
            + "/ancestor::div[2]//button[contains(@class,'mat-mdc-menu-trigger')]");
    public static final By PARAMETERS_LABEL = By.xpath("//app-cst-create-new-report//small[normalize-space()='Report Parameters*']");
    public static final By PARAMETERS_ADD = By.xpath("//app-cst-create-new-report//small[normalize-space()='Report Parameters*']"
            + "/ancestor::div[2]//button[contains(@class,'mat-mdc-menu-trigger')]");
    /** Open selection menu (campaigns or report parameters): "Select All" checkbox plus one checkbox per entry. */
    public static final By OPEN_MENU = By.cssSelector(".cdk-overlay-container .mat-mdc-menu-panel");
    public static final By MENU_BACKDROP = By.cssSelector(".cdk-overlay-backdrop");
    public static final By SAVE = By.xpath("//app-cst-create-new-report//button[span[contains(@class,'button_text')]"
            + "[contains(normalize-space(),'Save')]]");
    public static final By CANCEL = By.xpath("//app-cst-create-new-report//button[normalize-space()='Cancel']");

    // ==================== Date range / messages ====================

    /** Preset of an open date range picker (Last 7 Days, Last 30 Days, ...). */
    public static By dateRangeOption(String label) {
        return By.xpath("//li[contains(@class,'list-group-item')]//button[normalize-space()=" + xpathLiteral(label) + "]");
    }

    public static final By TOASTS = By.cssSelector(".alert-wrapper .alert");
    /** Error notifications (an empty-state message is not one of these). */
    public static final By ERROR_TOASTS = By.cssSelector(".alert-wrapper .alert-danger, .alert-wrapper .alert-error");

    /** XPath string literal that also works when the text contains a quote. */
    public static String xpathLiteral(String text) {
        if (!text.contains("'")) {
            return "'" + text + "'";
        }
        return "concat('" + text.replace("'", "', \"'\", '") + "')";
    }
}
