package locators.rcs;

import org.openqa.selenium.By;

/**
 * Locators for the RCS portal Templates module: template list (search, filters, date range, row menu),
 * View Details page, delete confirmation and the "New Message Template" form (Plain Text, Rich Text, Rich Card).
 */
public class TemplatesPageLocators {

    // ==================== Navigation ====================

    public static final By TEMPLATES_MENU = By.xpath("//span[normalize-space()='Templates']");
    public static final By LIST_PAGE_HEADER = By.xpath("//h5[normalize-space()='Templates']");
    public static final By CREATE_TEMPLATE_BUTTON = By.xpath("//button[normalize-space()='Create Template']");

    // ==================== List ====================

    // Header cells carry the column id as class "cdk-column-<id>"
    public static final By TABLE_HEADER_CELLS = By.cssSelector("th[class*='cdk-column-']");
    public static final By TABLE_ROWS = By.cssSelector("mat-row");
    public static final By SEARCH_BOX = By.cssSelector("input[type='search']");
    public static final By NO_RESULTS_MESSAGE = By.xpath("//h3[normalize-space()='No Results Found']");
    public static final By REFRESH_BUTTON = By.xpath("//button[.//em[contains(@class,'bi-arrow-clockwise')]]");

    // Column ids (td / th class "cdk-column-<id>")
    public static final String COL_NAME = "templateName";
    public static final String COL_ASSISTANT = "assistants";
    public static final String COL_STATUS = "requestStatus";
    public static final String COL_CATEGORY = "category";
    public static final String COL_OPERATOR = "operator";
    public static final String COL_TYPE = "type";
    public static final String COL_CREATED_ON = "createdOn";

    /** Cell of the given column inside a row (search relative to a mat-row element). */
    public static By cell(String columnId) {
        return By.cssSelector("td.cdk-column-" + columnId);
    }

    /** Cells of the given column for every listed row. */
    public static By columnCells(String columnId) {
        return By.cssSelector("mat-row td.cdk-column-" + columnId);
    }

    // Inside a row
    public static final By ROW_MENU_BUTTON = By.cssSelector("button.custom-dropdown-toggle-dots");
    public static final By ROW_VIEW_BUTTON = By.xpath(".//button[.//em[contains(@class,'bi-eye')]]");
    public static final By OPEN_ROW_MENU_DELETE = By
            .xpath("//div[contains(@class,'dropdown-menu') and contains(@class,'show')]//button[contains(normalize-space(),'Delete')]");

    // ==================== Filters ====================

    public static final By FILTERS_BUTTON = By.id("filtersDropdown");
    public static final By FILTER_PANEL = By.cssSelector("[aria-labelledby='filtersDropdown']");
    public static final By FILTER_OPERATOR_SELECT = By
            .cssSelector("[aria-labelledby='filtersDropdown'] ng-select[formcontrolname='bsp_name']");
    public static final By FILTER_APPLY_BUTTON = By
            .xpath("//*[@aria-labelledby='filtersDropdown']//button[normalize-space()='Apply']");
    public static final By APPLIED_FILTER_CHIPS = By.cssSelector("div.selected_filters div.bg-chip");
    public static final By CLEAR_ALL_FILTERS = By.xpath("//button[normalize-space()='Clear All']");

    // ==================== Date range ====================

    public static final By DATE_RANGE_INPUT = By.cssSelector("input[name='datePickerInput']");

    public static By dateRangeOption(String option) {
        return By.xpath("//li[contains(@class,'list-group-item')]//button[normalize-space()='" + option + "']"
                + " | //li[contains(@class,'list-group-item')][normalize-space()='" + option + "']");
    }

    // ==================== Delete confirmation ====================

    public static final By DELETE_MODAL = By.cssSelector("app-template-action-modal");
    public static final By DELETE_MODAL_TITLE = By.xpath("//app-template-action-modal//h4");
    public static final By DELETE_MODAL_TEMPLATE_NAME = By.xpath("//app-template-action-modal//p//strong");
    public static final By DELETE_MODAL_CONFIRM = By.xpath("//app-template-action-modal//button[normalize-space()='Delete']");

    // ==================== View Details ====================

    public static final By VIEW_PAGE_HEADER = By.xpath("//h5[normalize-space()='Template Overview']");
    public static final By VIEW_BACK_BUTTON = By.xpath("//button[.//em[contains(@class,'bi-chevron-left')]]");

    /** Value shown under a label on the View page, e.g. "Template Name". */
    public static By viewFieldValue(String label) {
        return By.xpath("//p[contains(@class,'text-muted')][normalize-space()='" + label + "']/following-sibling::*[1]");
    }

    // ==================== Create form - common fields ====================

    public static final By CREATE_PAGE_HEADER = By.xpath("//h5[normalize-space()='New Message Template']");
    public static final By CATEGORY_SELECT = By.cssSelector("ng-select#template_category");
    public static final By ASSISTANTS_SELECT = By.cssSelector("ng-select#assistants");
    // Chips of the multi-select (custom template: name, " - ", operator logo and name)
    public static final By SELECTED_ASSISTANTS = By.cssSelector("ng-select#assistants .ng-value");
    public static final By TEMPLATE_NAME_INPUT = By.id("template_name");
    public static final By VISIBLE_FIELD_ERRORS = By.cssSelector("div.invalid-feedback");
    public static final By TEMPLATE_TYPE_SELECT = By.cssSelector("ng-select#template_type");
    public static final By SUBMIT_BUTTON = By.cssSelector("button[type='submit']");

    // All options of the open ng-select panel (enabled and disabled - e.g. "No Items Found")
    public static final By OPEN_DROPDOWN_ALL_OPTIONS = By.xpath("//ng-dropdown-panel//div[contains(@class,'ng-option')]");
    public static final By OPEN_DROPDOWN_OPTIONS = AssistantsPageLocators.OPEN_DROPDOWN_OPTIONS;

    public static By openDropdownOption(String text) {
        return By.xpath("//ng-dropdown-panel//div[contains(@class,'ng-option') and not(contains(@class,'ng-option-disabled'))]"
                + "[normalize-space()='" + text + "']");
    }

    // ==================== Message content ====================

    public static final By MESSAGE_SECTION_HEADER = By.xpath("//h6[normalize-space()='Message Content']");
    public static final By MESSAGE_TEXTAREA = By.cssSelector("textarea[formcontrolname='message']");
    public static final By MESSAGE_ADD_VARIABLE = By.xpath("//h6[normalize-space()='Message Content']"
            + "/ancestor::div[.//textarea[@formcontrolname='message']][1]//button[contains(normalize-space(),'Add Variable')]");
    // Variable rows of the message ("provide variable name")
    public static final By MESSAGE_VARIABLE_INPUTS = By.cssSelector("input[formcontrolname='value']");

    // ==================== Buttons (Rich Text / Rich Card) ====================

    public static final By INTERACTIVE_BUTTONS_HEADER = By.xpath("//h6[normalize-space()='Interactive Buttons']");
    public static final By NON_INTERACTIVE_BUTTONS_HEADER = By.xpath("//h6[normalize-space()='Non-Interactive Buttons']");
    public static final By ADD_BUTTON = By.xpath("//button[contains(normalize-space(),'Add Button')]");
    public static final By BUTTON_CARDS = By.xpath("//div[contains(@class,'bg-light')][.//ng-select[@formcontrolname='btn_name']]");

    /** n-th (1-based) button card. */
    public static By buttonCard(int index) {
        return By.xpath("(//div[contains(@class,'bg-light')][.//ng-select[@formcontrolname='btn_name']])[" + index + "]");
    }

    /** Control with the given formcontrolname inside the n-th button card (input, ng-select or date picker). */
    public static By buttonCardControl(int index, String formControlName) {
        return By.xpath("(//div[contains(@class,'bg-light')][.//ng-select[@formcontrolname='btn_name']])[" + index + "]"
                + "//*[@formcontrolname='" + formControlName + "']");
    }

    /** Text input of a date picker (start_time / end_time) inside the n-th button card. */
    public static By buttonCardDateInput(int index, String formControlName) {
        return By.xpath("(//div[contains(@class,'bg-light')][.//ng-select[@formcontrolname='btn_name']])[" + index + "]"
                + "//app-date-time-picker[@formcontrolname='" + formControlName + "']//input");
    }

    // Button type options and the fields each one shows (formcontrolname) - read from the live form
    public static final String BTN_DIALER = "Dialer Action";
    public static final String BTN_VISIT_WEBSITE = "Visit Website";
    public static final String BTN_QUICK_REPLY = "Quick Reply";
    public static final String BTN_LOCATION = "Location";
    public static final String BTN_CALENDAR = "Calendar";
    public static final String BTN_WEBVIEW = "Website (Webview)";

    // ==================== Date-time picker (Calendar button) ====================

    public static final By OPEN_DATE_PICKER = By
            .xpath("//div[contains(@class,'dropdown-menu') and contains(@class,'show')][.//ngb-datepicker]");
    public static final By DATE_PICKER_MONTH = By
            .xpath("//div[contains(@class,'dropdown-menu') and contains(@class,'show')]//select[@aria-label='Select month']");
    public static final By DATE_PICKER_YEAR = By
            .xpath("//div[contains(@class,'dropdown-menu') and contains(@class,'show')]//select[@aria-label='Select year']");
    public static final By DATE_PICKER_CONFIRM = By
            .xpath("//div[contains(@class,'dropdown-menu') and contains(@class,'show')]//button[normalize-space()='Confirm']");

    /** Day cell by its aria-label, e.g. "Thursday, December 24, 2026". */
    public static By datePickerDay(String ariaLabel) {
        return By.xpath("//div[contains(@class,'dropdown-menu') and contains(@class,'show')]"
                + "//div[@role='gridcell' and @aria-label='" + ariaLabel + "']");
    }

    // ==================== Rich Card ====================

    public static final By CARD_ORIENTATION_SELECT = By.cssSelector("ng-select[formcontrolname='orientation']");
    public static final By CARD_HEIGHT_SELECT = By.cssSelector("ng-select[formcontrolname='media_height_or_width']");
    public static final By UPLOAD_MEDIA_BUTTON = By.xpath("//button[normalize-space()='Upload Media']");
    public static final By MEDIA_FILE_INPUT = By.id("fileInput");
    public static final By MEDIA_MODAL_PREVIEW = By.xpath("//ngb-modal-window//*[self::img or self::video][contains(@src,'/uploads/')]");
    public static final By MEDIA_MODAL_SAVE = By.xpath("//ngb-modal-window//button[normalize-space()='Save']");
    public static final By MEDIA_URL_VALUE = By.xpath("//span[contains(normalize-space(),'Media URL')]"
            + "/following-sibling::div//div[contains(@class,'form-control')]");
    public static final By CARD_TITLE_TEXTAREA = By.cssSelector("textarea[formcontrolname='card_title']");

    // ==================== Submit result ====================

    public static final By TOASTS = By.cssSelector(".alert-wrapper .alert");
    public static final By ERROR_TOASTS = By.cssSelector(".alert-wrapper .alert.alert-error");
    public static final By SUBMIT_CONFIRMATION_MODAL = By
            .xpath("//ngb-modal-window[.//*[contains(normalize-space(),'Template approval initiated successfully')]]");
    public static final By GO_TO_TEMPLATES_LIST = By.xpath("//ngb-modal-window//button[normalize-space()='Go to templates List']");
}
