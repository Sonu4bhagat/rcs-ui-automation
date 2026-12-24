package locators.rcs;

import org.openqa.selenium.By;

/**
 * Locators of the RCS portal Dashboard (route /rcs/cst/&lt;id&gt;/dashboard): side menu entry, heading, the Assistants
 * dropdown and the details of the selected assistant. Also the parts of Manage Assistants and View Assistant that
 * pages.rcs.RCSDashboardPage reads as its reference data (approval status and expected details).
 */
public final class RCSDashboardLocators {

    private RCSDashboardLocators() {
    }

    // ==================== Side menu / page ====================

    public static final By DASHBOARD_MENU = By.xpath("//li[contains(@class,'nav-link')][.//span[normalize-space()='Dashboard']]");
    public static final By DASHBOARD_MENU_ACTIVE = By.xpath("//li[contains(@class,'nav-link') and contains(@class,'active')]"
            + "[.//span[normalize-space()='Dashboard']]");
    public static final By PAGE = By.cssSelector("app-dashboard");
    public static final By HEADING = By.cssSelector("app-dashboard .top_header_options h5");
    /** Service account shown in the portal header ("Service Account rcs..."). */
    public static final By HEADER_SERVICE_ACCOUNT = By.cssSelector(".hdr_sv_act h6");
    /** Error messages of the portal (toasts). */
    public static final By ERROR_TOASTS = By.cssSelector(".alert-wrapper .alert-danger, .alert-wrapper .alert-error");

    // ==================== Assistants dropdown ====================

    public static final By ASSISTANT_LABEL = By.cssSelector("app-dashboard label[for='dashboard_assistants']");
    public static final By ASSISTANT_SELECT = By.cssSelector("app-dashboard ng-select.assistant-select");
    public static final By ASSISTANT_SELECT_CONTAINER = By.cssSelector("app-dashboard ng-select.assistant-select .ng-select-container");
    /** Name and status badge of the assistant shown in the closed dropdown. */
    public static final By SELECTED_NAME = By.cssSelector("app-dashboard ng-select.assistant-select .ng-value span.text-primary,"
            + " app-dashboard ng-select.assistant-select .ng-value strong");
    public static final By SELECTED_STATUS = By.cssSelector("app-dashboard ng-select.assistant-select .ng-value .status_text");
    public static final By DROPDOWN_PANEL = By.cssSelector("ng-dropdown-panel");
    /** Every entry of the open panel; "No items found" is an ng-option-disabled entry. */
    public static final By DROPDOWN_OPTIONS = By.cssSelector("ng-dropdown-panel .ng-option");
    /** Inside an option: the assistant name and its status badge. */
    public static final By OPTION_NAME = By.cssSelector("strong, span.text-primary");
    public static final By OPTION_STATUS = By.cssSelector(".status_text");

    // ==================== Selected assistant details ====================

    /** One labelled block per field: span.label + p (text) or img (icon / cover). */
    public static final By DETAIL_BLOCKS = By.cssSelector("app-dashboard .info_label_para");
    public static final By DETAIL_LABEL = By.cssSelector("span.label");
    public static final By DETAIL_VALUE = By.cssSelector("p");

    // ==================== Reference data: Manage Assistants list ====================

    public static final By LIST_ROWS = By.cssSelector("mat-row, tr.mat-mdc-row");
    public static final By LIST_CELL_NAME = By.cssSelector(".cdk-column-assistantName");
    public static final By LIST_CELL_SERVICE_ACCOUNT = By.cssSelector(".cdk-column-services");
    public static final By LIST_CELL_STATUS = By.cssSelector(".cdk-column-status");
    /** Eye icon of a row (relative to the row). */
    public static final By ROW_VIEW_BUTTON = By.xpath(".//em[contains(@class,'bi-eye')]/ancestor::button[1]");

    // ==================== Reference data: View Assistant ====================

    public static final By VIEW_PAGE = By.cssSelector("app-sa-cc-view-assistants");
    /** One block per field: p.text-muted label + h6 (text) or img. */
    public static final By VIEW_FIELD_BLOCKS = By.cssSelector("app-sa-cc-view-assistants .col");
}
