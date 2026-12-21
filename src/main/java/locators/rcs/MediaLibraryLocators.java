package locators.rcs;

import org.openqa.selenium.By;

/**
 * Locators for the RCS portal Media Library (/rcs/cst/&lt;service id&gt;/media/{all|documents|images|videos}):
 * category tabs, search, date range, media cards and their Settings menu, Upload / Confirm / Delete / Preview dialogs.
 */
public class MediaLibraryLocators {
    // ==================== Page ====================

    /** Side menu entry (exact text, so it never matches the page heading). */
    public static final By MEDIA_LIBRARY_MENU = By.xpath("//span[normalize-space()='Media Library']");
    public static final By PAGE_HEADING = By.xpath("//h5[contains(@class,'main_title')]");
    public static final By UPLOAD_MEDIA = By.xpath("//button[.//span[contains(@class,'button_text')][contains(normalize-space(.),'Upload Media')]]");

    // ==================== Category tabs ====================

    public static final By CATEGORY_TABS = By.cssSelector("a.mat-mdc-tab-link[role='tab']");
    public static final By SELECTED_TAB = By.cssSelector("a.mat-mdc-tab-link[role='tab'][aria-selected='true']");

    public static By categoryTab(String name) {
        return By.xpath("//a[@role='tab'][normalize-space()='" + name + "']");
    }

    // ==================== Search / date range / pagination ====================

    public static final By SEARCH_INPUT = By.cssSelector("input[placeholder='Search By Name']");
    public static final By DATE_RANGE_INPUT = By.cssSelector("input[name='datePickerInput']");

    public static By dateRangeOption(String option) {
        return By.xpath("//li[contains(@class,'list-group-item')][normalize-space()='" + option + "']");
    }

    public static final By PAGINATION_NEXT = By.xpath("//ngb-pagination//li[contains(@class,'page-item')][.//a[@aria-label='Next']]");
    public static final By PAGINATION_FIRST_PAGE = By.xpath("//ngb-pagination//li[contains(@class,'page-item')]/a[normalize-space()='1']");

    // ==================== Media cards ====================

    public static final By MEDIA_CARDS = By.cssSelector("button.card");
    public static final By EMPTY_MESSAGE = By.xpath("//div[contains(@class,'empty_template')]//h4");

    /** Card whose title is exactly this file name. */
    public static By mediaCard(String fileName) {
        return By.xpath("//button[contains(@class,'card')][.//h6[contains(@class,'card-title')][normalize-space()="
                + xpathLiteral(fileName) + "]]");
    }

    public static By cardTitle(String fileName) {
        return By.xpath("//h6[contains(@class,'card-title')][normalize-space()=" + xpathLiteral(fileName) + "]");
    }

    public static By cardSettings(String fileName) {
        return By.xpath("//button[contains(@class,'card')][.//h6[contains(@class,'card-title')][normalize-space()="
                + xpathLiteral(fileName) + "]]//button[@mattooltip='Settings']");
    }

    /** Item of the open card Settings menu (Download / Delete). */
    public static By settingsMenuItem(String item) {
        return By.xpath("//div[contains(@class,'mat-mdc-menu-panel')]//a[contains(@class,'dropdown-item')][normalize-space()='" + item + "']");
    }

    public static final By OPEN_MENU_BACKDROP = By.cssSelector(".cdk-overlay-backdrop");

    // ==================== Dialogs ====================

    /** Media Upload dialog (opened by Upload Media). */
    public static final By UPLOAD_DIALOG = By.xpath("//div[contains(@class,'modal-content')][.//h4[normalize-space()='Media Upload']]");
    public static final By UPLOAD_DIALOG_FILE_INPUT = By.xpath("//div[contains(@class,'modal-content')][.//h4[normalize-space()='Media Upload']]//input[@type='file']");
    public static final By UPLOAD_DIALOG_FORMAT_LINES = By.xpath("//div[contains(@class,'modal-content')][.//h4[normalize-space()='Media Upload']]//div[contains(@class,'files_supported')]//p");
    public static final By UPLOAD_DIALOG_CLOSE = By.xpath("//div[contains(@class,'modal-content')][.//h4[normalize-space()='Media Upload']]//div[contains(@class,'modal-footer')]//button[normalize-space()='Close']");

    /** "Confirm File Upload - You have selected the file: x. Do you want to proceed?" */
    public static final By CONFIRM_UPLOAD_DIALOG = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Confirm File Upload']]");
    public static final By CONFIRM_UPLOAD_FILE_NAME = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Confirm File Upload']]//strong");
    public static final By CONFIRM_UPLOAD_PROCEED = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Confirm File Upload']]//button[normalize-space()='Proceed']");
    public static final By CONFIRM_UPLOAD_CANCEL = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Confirm File Upload']]//button[normalize-space()='Cancel']");

    /** "Delete Selected File - Are you sure want to delete file x?" */
    public static final By DELETE_DIALOG = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Delete Selected File']]");
    public static final By DELETE_DIALOG_FILE_NAME = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Delete Selected File']]//h6/span");
    public static final By DELETE_DIALOG_CONFIRM = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Delete Selected File']]//button[normalize-space()='Delete']");
    public static final By DELETE_DIALOG_CANCEL = By.xpath("//div[contains(@class,'modal-content')][.//h5[normalize-space()='Delete Selected File']]//button[normalize-space()='Cancel']");

    /** Media Preview dialog (opened by clicking a card): image, Download and a Full Name / File Type / ... list. */
    public static final By PREVIEW_DIALOG = By.xpath("//div[contains(@class,'modal-content')][.//h4[normalize-space()='Media Preview']]");
    public static final By PREVIEW_IMAGE = By.xpath("//div[contains(@class,'modal-content')][.//h4[normalize-space()='Media Preview']]//div[contains(@class,'media_preview_placeholder')]//img");
    public static final By PREVIEW_CLOSE = By.xpath("//div[contains(@class,'modal-content')][.//h4[normalize-space()='Media Preview']]//button[contains(@class,'btn-close')]");

    /** Toasts: "Success! File uploaded successfully", "Warning! Invalid file type", "Selected file deleted successfully!" */
    public static final By TOASTS = By.cssSelector(".alert-wrapper .alert");

    /** XPath string literal that also works when the text contains a quote. */
    public static String xpathLiteral(String text) {
        if (!text.contains("'")) {
            return "'" + text + "'";
        }
        if (!text.contains("\"")) {
            return "\"" + text + "\"";
        }
        return "concat('" + text.replace("'", "',\"'\",'") + "')";
    }
}
