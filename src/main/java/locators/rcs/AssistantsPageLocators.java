package locators.rcs;

import org.openqa.selenium.By;

public class AssistantsPageLocators {

    // Table headers
    public static final By HEADER_ASSISTANT_NAME = By.xpath("//th[normalize-space()='Assistant Name']");
    public static final By HEADER_CREATED_BY = By.xpath("//th[normalize-space()='Created By']");
    public static final By HEADER_CREATED_ON = By.xpath("//th[normalize-space()='Created On']");
    public static final By HEADER_UPDATED_ON = By.xpath("//th[normalize-space()='Updated On']");
    public static final By HEADER_STATUS = By.xpath("//th[normalize-space()='Status']");
    public static final By HEADER_SERVICE_ACCOUNT = By.xpath("//th[normalize-space()='Service Account']");
    public static final By HEADER_OPERATOR = By.xpath("//th[normalize-space()='Operator']");

    // Manage Assistants list page (title is an <h5 class="main_title">)
    public static final By LIST_PAGE_TITLE = By.xpath("//*[self::h4 or self::h5][normalize-space()='Manage Assistants']");

    // ---- RCS portal side menu (shown on every RCS portal page after SSO)
    public static final By MANAGE_ASSISTANTS_MENU = By.xpath("//span[normalize-space()='Manage Assistants']"
            + " | //a[normalize-space()='Manage Assistants']");
    // Route of the Manage Assistants list - used when the side menu cannot be clicked
    public static final String ASSISTANT_LIST_PATH = "/cc/assistants";

    // ---- List toolbar
    public static final By DOWNLOAD_BUTTON = By.xpath("//button[contains(@class,'download') or contains(@title,'Download')]"
            + " | //em[contains(@class,'bi-download')]");
    // Status cell of every listed row
    public static final By ROW_STATUS_CELLS = By
            .xpath("//td[contains(@class,'cdk-column-') and contains(translate(@class,'S','s'),'status')]");

    // Message when no assistant exists
    public static final By NO_ASSISTANT_MESSAGE = By
            .xpath("//p[contains (text(),'Check your search criteria or create a new assistant')]");

    // Edit Assistant
    public static final By THREE_DOT_MENU = By.xpath("//button[@aria-label='Assistants Action Options']");
    public static final By EDIT_BUTTON = By.xpath("//a[contains(@class,'dropdown-item') and normalize-space()='Edit']");
    public static final By EDIT_PAGE_HEADER = By.xpath("//*[self::h4 or self::h5][normalize-space()='Edit Assistant']");

    // View Assistant (eye icon in each row; first match = first row)
    public static final By FIRST_ROW_VIEW_ICON = By.xpath("(//td//i[contains(@class,'bi-eye')]"
            + " | //td//*[contains(@class,'eye')] | //td//*[contains(@title,'View')])[1]");
    // Value shown under the "Assistant Name" label on the View Assistant page
    public static final By VIEW_ASSISTANT_NAME = By
            .xpath("//*[normalize-space(text())='Assistant Name']/following::*[not(*)][normalize-space()][1]");

    // Assistant search
    public static final By FIRST_ASSISTANT_NAME = By.xpath("//p[@class='mat-mdc-tooltip-trigger text-truncate']");
    public static final By SEARCH_BOX = By.xpath("//input[@type='search']");
    public static final By ASSISTANT_NAME_CELLS = By.xpath("//td[contains(@class, 'cdk-column-assistantName')]");
    // Status cell of the first listed row (mat-table cell class cdk-column-<status column>)
    public static final By FIRST_ROW_STATUS = By
            .xpath("(//td[contains(@class,'cdk-column-') and contains(translate(@class,'S','s'),'status')])[1]");

    // Assistant table header locator
    // public static final By ASSISTANT_TABLE_HEADER = By.xpath("//h4[contains
    // (text(),'Edit Assistant')]");

    public static final By EDIT_ASSISTANT_FORM = EDIT_PAGE_HEADER;

    // ---- Add / Edit wizard (mat-stepper: Basic, Branding, Contact, Verification, Done)
    // Every step has its own Next button; only the current step's one is displayed
    public static final By STEPPER_NEXT = By.xpath("//button[contains(@class,'mat-stepper-next')]");
    public static final By CURRENT_STEP_HEADER = By.xpath("//mat-step-header[@aria-selected='true']");

    // Step 1 - Basic
    public static final By ASSISTANT_NAME_INPUT = By.xpath("//input[@formcontrolname='assistantName']");
    public static final By OPERATOR_TYPE_SELECT = By.xpath("//ng-select[@formcontrolname='bsp_name']");
    public static final By ASSISTANT_CATEGORY_SELECT = By.xpath("//ng-select[@formcontrolname='assistant_use_case']");
    // Billing Category options load after an Assistant Category is chosen
    public static final By BILLING_CATEGORY_SELECT = By.xpath("//ng-select[@formcontrolname='billing_category']");
    public static final By ASSISTANT_DESCRIPTION_INPUT = By.id("description");
    // Options of the ng-select dropdown that is open
    public static final By OPEN_DROPDOWN_OPTIONS = By
            .xpath("//ng-dropdown-panel//div[contains(@class,'ng-option') and not(contains(@class,'ng-option-disabled'))]");

    // Step 2 - Branding: each upload opens a "Crop Image" dialog that must be saved
    public static final By COVER_IMAGE_UPLOAD = By.id("coverImg");
    public static final By ICON_IMAGE_UPLOAD = By.id("iconImg");
    public static final By CROP_IMAGE_SAVE_BUTTON = By
            .xpath("//*[normalize-space()='Crop Image']/ancestor::*[.//button[normalize-space()='Save']][1]//button[normalize-space()='Save']");
    // "Confirm File Upload - Do you want to proceed?" shown after an upload / crop
    public static final By CONFIRM_UPLOAD_PROCEED_BUTTON = By
            .xpath("//*[normalize-space()='Confirm File Upload']/ancestor::*[.//button[normalize-space()='Proceed']][1]//button[normalize-space()='Proceed']");

    // Step 3 - Contact (contact person, then phone / website / email rows, then policy URLs)
    public static final By CONTACT_FULL_NAME = By.xpath("//input[@formcontrolname='full_name']");
    public static final By CONTACT_MOBILE = By.xpath("//input[@formcontrolname='mobile_number']");
    public static final By CONTACT_DESIGNATION = By.xpath("//input[@formcontrolname='designation']");
    public static final By CONTACT_EMAIL = By.xpath("//input[@formcontrolname='email_id']");
    public static final By DISPLAY_NAME_INPUTS = By.xpath("//input[@formcontrolname='label']"); // phone, website, email - in this order
    public static final By MOBILE_NUMBER_INPUT = By.xpath("//input[@formcontrolname='phoneNumber']");
    public static final By MOBILE_NUMBER_FIELD = MOBILE_NUMBER_INPUT;
    public static final By BUSINESS_WEBSITE_INPUT = By.xpath("//input[@formcontrolname='uri']");
    public static final By WEBSITE_URL_FIELD = BUSINESS_WEBSITE_INPUT;
    public static final By EMAIL_ADDRESS_FIELD = By.xpath("//input[@formcontrolname='address']");
    public static final By PRIVACY_URL_FIELD = By.xpath("//input[@formcontrolname='privacyPolicy']");
    public static final By TERMS_URL_FIELD = By.xpath("//input[@formcontrolname='termsAndConditions']");
    public static final By MOBILE_PREVIEW_SECTION = By
            .xpath("//*[contains(@class, 'small') and (contains(text(), '9') or contains(text(), 'http'))]");

    // Step 4 - Verification
    public static final By VERIFICATION_SCREENSHOT_UPLOAD = By.id("verificationScreenshotImg");
    // Required rich-text answers ("How do you obtain opt-in ...", "What actions trigger messages ...", ...)
    public static final By VERIFICATION_TEXT_EDITORS = By.xpath("//div[contains(@class,'ql-editor') and @contenteditable='true']");
    public static final By SUBMIT_BUTTON = By.xpath("//button[normalize-space()='Submit']");
    public static final By UPDATE_ASSISTANT_BUTTON = By.xpath("//button[normalize-space()='Update Assistant']");

    // Step 5 - Done
    public static final By GOT_IT_BUTTON = By
            .xpath("//button[normalize-space()='Go to Manage Assistants' or contains(normalize-space(),'Go to Assistant')]");
    // Leaf elements only: "//*[contains(normalize-space(),...)]" also matched <body> (the hidden Done step is in
    // the DOM from the start), so the wait passed while Submit was still saving
    public static final By SUCCESS_MESSAGE = By
            .xpath("//*[not(*)][contains(normalize-space(),'Assistant Approval initiated successfully')]"
                    + " | //button[normalize-space()='Go to Manage Assistants']");

    // ---- List filters
    public static final By CALENDAR_ICON = By.xpath("//input[@name='datePickerInput']");
    public static final By LAST_7_DAYS = By.xpath("//li[contains(@class,'list-group-item')][normalize-space()='Last 7 Days']");
    public static final By LAST_30_DAYS = By.xpath("//li[contains(@class,'list-group-item')][normalize-space()='Last 30 Days']");
    public static final By FILTER_BUTTON = By.xpath("//button[@id='serviceAccountsDropDown']");
    // The Filters panel has Operator Type and Status dropdowns - this is Status
    public static final By STATUS_DROPDOWN = By.xpath("//ng-select[@formcontrolname='approval_status']");
    public static final By STATUS_OPTIONS = OPEN_DROPDOWN_OPTIONS;
    public static final By APPLY_FILTER_BUTTON = By.xpath("//button[normalize-space()='Apply']");

    public static final By ADD_NEW_ASSISTANT_BUTTON = By.xpath("//button[normalize-space()='Add New']");

    // ---- RCS header user menu (chevron beside the user name opens a mat-menu with "Sign out")
    public static final By USER_MENU_TOGGLE = By.xpath("//header//em[contains(@class,'bi-chevron-down')]");
    public static final By SIGN_OUT_BUTTON = By
            .xpath("//button[contains(@class,'mat-mdc-menu-item')][normalize-space()='Sign out']");
    // "Leave the Application? Are you sure you want to Logout" dialog -> "Yes, Logout"
    public static final By SIGN_OUT_CONFIRM = By.xpath("//button[normalize-space()='Yes, Logout']");
    public static final By LOGIN_PAGE = By.xpath("//input[@type='email'] | //input[@type='password'] | //h1[contains(text(),'Login')]");
    // public static final By FILTER_CLEAR = By.xpath("//em[@class = 'bi
    // bi-x-circle']");

}
