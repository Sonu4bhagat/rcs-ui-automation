package locators.rcs;

import org.openqa.selenium.By;

/**
 * Locators of the RCS portal Capability Check page (route /rcs/cst/&lt;id&gt;/capability): listing, search, date range,
 * Refresh, and the Upload File -&gt; Confirmation -&gt; Preview dialogs. Used by pages.rcs.CapabilityCheckPage.
 */
public final class CapabilityCheckLocators {

    private CapabilityCheckLocators() {
    }

    // ==================== Page ====================

    public static final By CAPABILITY_CHECK_MENU = By.xpath("//span[normalize-space()='Capability Check']");
    public static final By PAGE_HEADING = By.cssSelector("h5.main_title");
    public static final By UPLOAD_FILE_BUTTON = By.xpath("//button[normalize-space()='Upload File']");
    public static final By SEARCH_INPUT = By.cssSelector("input[placeholder='Search By File Name']");
    /**
     * Icon-only Refresh button next to the date range (reloads the list data). Not "button.btn-icon.btn-primary"
     * alone: the Upload File button has the same classes.
     */
    public static final By REFRESH_BUTTON = By.xpath("//input[@name='datePickerInput']"
            + "/preceding::button[contains(@class,'btn-icon') and normalize-space()=''][1]");
    public static final By DATE_RANGE_INPUT = By.cssSelector("input[name='datePickerInput']");

    public static By dateRangeOption(String option) {
        return By.xpath("//li[contains(@class,'list-group-item')][normalize-space()=" + xpathLiteral(option) + "]");
    }

    // ==================== Listing ====================

    public static final By TABLE = By.cssSelector("mat-table, table[mat-table], .mat-mdc-table");
    public static final By HEADER_CELLS = By.cssSelector("mat-header-cell, th[mat-header-cell], .mat-mdc-header-cell, th");
    public static final By ROWS = By.cssSelector("mat-row, tr[mat-row], .mat-mdc-row");
    public static final By NO_RESULTS = By.xpath("//h3[normalize-space()='No Results Found']");

    // ==================== Upload File dialog ====================

    public static final By UPLOAD_DIALOG_TITLE = By.xpath("//h4[contains(@class,'modal-title')][normalize-space()='Upload File']");
    public static final By ASSISTANT_SELECT = By.cssSelector("ng-select#assistantControl");
    public static final By OPEN_DROPDOWN_OPTIONS = By.cssSelector("ng-dropdown-panel .ng-option");
    public static final By FILE_INPUT = By.cssSelector("input[type='file'][accept*='csv']");
    public static final By UPLOAD_DIALOG_CLOSE = By.xpath("//h4[normalize-space()='Upload File']"
            + "/ancestor::*[contains(@class,'modal-content')][1]//button[translate(normalize-space(),'CLOSE','close')='close'"
            + " or contains(@class,'btn-close') or @aria-label='Close']");

    // ==================== Confirmation dialog ====================

    public static final By CONFIRM_TITLE = By.xpath("//h5[normalize-space()='Confirmation']");
    public static final By CONFIRM_FILE_NAME = By.xpath("//h5[normalize-space()='Confirmation']"
            + "/ancestor::*[contains(@class,'modal-content')][1]//strong");
    public static final By CONFIRM_PROCEED = By.xpath("//h5[normalize-space()='Confirmation']"
            + "/ancestor::*[contains(@class,'modal-content')][1]//button[normalize-space()='Proceed']");
    public static final By CONFIRM_CANCEL = By.xpath("//h5[normalize-space()='Confirmation']"
            + "/ancestor::*[contains(@class,'modal-content')][1]//button[normalize-space()='Cancel']");

    // ==================== Preview dialog ====================

    public static final By PREVIEW_TITLE = By.xpath("//h5[normalize-space()='Preview']");
    public static final By PREVIEW_FILE_NAME = By.cssSelector("input#preview_file_name");
    public static final By HEADER_SELECT = By.cssSelector("ng-select#selected_header");
    public static final By PREVIEW_UPLOAD = By.xpath("//h5[normalize-space()='Preview']"
            + "/ancestor::*[contains(@class,'modal-content')][1]//div[contains(@class,'modal-footer')]//button[normalize-space()='Upload']");
    public static final By PREVIEW_CANCEL = By.xpath("//h5[normalize-space()='Preview']"
            + "/ancestor::*[contains(@class,'modal-content')][1]//div[contains(@class,'modal-footer')]//button[normalize-space()='Cancel']");

    // ==================== Messages ====================

    public static final By TOASTS = By.cssSelector(".alert-wrapper .alert");
    /** Inline validation texts inside an open dialog. */
    public static final By DIALOG_ERRORS = By.cssSelector(".modal-content .text-danger, .modal-content .invalid-feedback,"
            + " .modal-content .error, .modal-content mat-error");

    /** XPath string literal that also works when the text contains a quote. */
    public static String xpathLiteral(String text) {
        if (!text.contains("'")) {
            return "'" + text + "'";
        }
        return "concat('" + text.replace("'", "', \"'\", '") + "')";
    }
}
