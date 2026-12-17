package pages.rcs;

import locators.rcs.AssistantsPageLocators;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import utils.TestUtil;

import java.io.File;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Page object for the RCS Manage Assistants list (headers, search, filters) and the Add / Edit assistant
 * wizard (mat-stepper: Basic, Branding, Contact, Verification, Done). Used by EnterpriseRCSAssistantFlowTest.
 */
public class AssistantsPage {

    private static final String IMAGE_DIR = "src/main/resources/image/";
    private static final Duration EDIT_STEP_TIMEOUT = Duration.ofSeconds(90);

    WebDriver driver;
    WebDriverWait wait;

    public AssistantsPage(WebDriver driver) {
        this.driver = driver;
        int timeout = base.DriverFactory.isHeadlessModeEnabled() ? 45 : 30;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(timeout));
    }

    // ==================== RCS portal ====================

    /** True when the browser is on the RCS portal (its side menu with Manage Assistants is shown). */
    public boolean isOnRCSPortal() {
        try {
            wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.MANAGE_ASSISTANTS_MENU));
            return true;
        } catch (org.openqa.selenium.TimeoutException e) {
            return false;
        }
    }

    /**
     * Opens Manage Assistants from the RCS portal side menu (or its route when the menu cannot be clicked) and
     * waits for the list. Returns the list URL, which {@link #openAssistantList(String)} reloads later.
     */
    public String navigateToManageAssistants() {
        try {
            wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.MANAGE_ASSISTANTS_MENU)).click();
        } catch (org.openqa.selenium.TimeoutException e) {
            java.net.URI current = java.net.URI.create(driver.getCurrentUrl());
            driver.get(current.getScheme() + "://" + current.getAuthority() + AssistantsPageLocators.ASSISTANT_LIST_PATH);
        }
        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.LIST_PAGE_TITLE));
        waitForListOrNoData();
        return driver.getCurrentUrl();
    }

    // ==================== List ====================

    public WebElement getSearchBox() {
        return driver.findElement(AssistantsPageLocators.SEARCH_BOX);
    }

    public List<WebElement> getAssistantNameCells() {
        return driver.findElements(AssistantsPageLocators.ASSISTANT_NAME_CELLS);
    }

    /** Name shown in the first row of the list. */
    public String getFirstAssistantName() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.FIRST_ASSISTANT_NAME))
                .getText().trim();
    }

    public List<WebElement> getNoAssistantMessage() {
        return driver.findElements(AssistantsPageLocators.NO_ASSISTANT_MESSAGE);
    }

    /** True when the list shows the "no assistants" message instead of rows. */
    public boolean isNoAssistantMessageDisplayed() {
        List<WebElement> message = getNoAssistantMessage();
        return !message.isEmpty() && message.get(0).isDisplayed();
    }

    /** Waits for the list to show either its table headers or the "no assistants" message. */
    public void waitForListOrNoData() {
        wait.until(ExpectedConditions.or(
                ExpectedConditions.presenceOfElementLocated(AssistantsPageLocators.NO_ASSISTANT_MESSAGE),
                ExpectedConditions.presenceOfElementLocated(AssistantsPageLocators.HEADER_ASSISTANT_NAME)));
    }

    /** True when all assistant table headers are displayed. */
    public boolean verifyAssistantHeaders() {
        By[] headers = { AssistantsPageLocators.HEADER_ASSISTANT_NAME, AssistantsPageLocators.HEADER_CREATED_BY,
                AssistantsPageLocators.HEADER_CREATED_ON, AssistantsPageLocators.HEADER_UPDATED_ON,
                AssistantsPageLocators.HEADER_STATUS, AssistantsPageLocators.HEADER_SERVICE_ACCOUNT };
        for (By header : headers) {
            if (!wait.until(ExpectedConditions.visibilityOfElementLocated(header)).isDisplayed()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Searches the list for an assistant and returns the name shown (the list shows names in its own letter
     * case, e.g. "TestAssistant_1" as "Testassistant_1" - compare ignoring case). Tries again every few seconds,
     * up to 5 minutes, and leaves the assistant as the first listed row.
     */
    public String waitForAssistantInSearch(String expectedName) {
        // On staging a new or renamed assistant sometimes takes a few minutes to show in the list and in its search
        // (other times it shows at once). Each round reloads the list (fresh data), checks the top row (the list is
        // newest first), then searches. Either way the assistant ends up as the first listed row, which the row
        // actions (view / edit) use.
        return new WebDriverWait(driver, Duration.ofSeconds(300), Duration.ofSeconds(10))
                .ignoring(StaleElementReferenceException.class)
                .until(d -> {
                    reloadList();
                    String top = d.findElements(AssistantsPageLocators.FIRST_ASSISTANT_NAME).stream()
                            .map(e -> e.getText().trim()).findFirst().orElse("");
                    if (top.equalsIgnoreCase(expectedName)) {
                        return top;
                    }
                    searchFor(expectedName);
                    return d.findElements(AssistantsPageLocators.FIRST_ASSISTANT_NAME).stream()
                            .map(e -> e.getText().trim()).filter(t -> t.equalsIgnoreCase(expectedName))
                            .findFirst().orElse(null);
                });
    }

    // Reloads the list page so it fetches fresh data, and waits for its rows (or the no-data message)
    private void reloadList() {
        driver.navigate().refresh();
        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.LIST_PAGE_TITLE));
        wait.until(ExpectedConditions.or(
                ExpectedConditions.presenceOfElementLocated(AssistantsPageLocators.NO_ASSISTANT_MESSAGE),
                ExpectedConditions.presenceOfElementLocated(AssistantsPageLocators.FIRST_ASSISTANT_NAME)));
    }

    // Types into the list's search box (empty text clears it) and gives the list a moment to reload
    private void searchFor(String text) {
        WebElement search = wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.SEARCH_BOX));
        search.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        if (!text.isEmpty()) {
            search.sendKeys(text);
        }
        pause(3000);
    }

    private void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** True when the Manage Assistants list (not the Add / Edit wizard) is shown. */
    public boolean isOnAssistantList() {
        return driver.getCurrentUrl().replaceAll("[?#].*$", "").endsWith("/assistants")
                && !driver.findElements(AssistantsPageLocators.LIST_PAGE_TITLE).isEmpty();
    }

    /**
     * Loads the Manage Assistants list afresh - leaves a wizard a previous test left open and clears any search
     * or filter.
     */
    public void openAssistantList(String listUrl) {
        driver.get(listUrl);
        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.LIST_PAGE_TITLE));
        wait.until(ExpectedConditions.or(
                ExpectedConditions.presenceOfElementLocated(AssistantsPageLocators.NO_ASSISTANT_MESSAGE),
                ExpectedConditions.presenceOfElementLocated(AssistantsPageLocators.FIRST_ASSISTANT_NAME)));
    }

    /**
     * Filters the list by the "Last 30 Days" date range and a randomly chosen approval status, then waits for
     * the list to reload. Returns the status selected.
     */
    public String applyLast30DaysAndRandomStatusFilter() {
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.CALENDAR_ICON)).click();
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.LAST_30_DAYS)).click();
        return filterByStatus(options -> options.get(new Random().nextInt(options.size())));
    }

    /**
     * Filters the list by the approval status whose name contains the given text (ignoring case, e.g. "Pending")
     * and waits for the list to reload. Returns the status selected.
     */
    public String applyStatusFilter(String status) {
        return filterByStatus(options -> options.stream()
                .filter(o -> o.getText().toLowerCase().contains(status.toLowerCase())).findFirst()
                .orElseThrow(() -> new IllegalStateException("No '" + status + "' option in the Status filter. Options: "
                        + options.stream().map(o -> o.getText().trim()).toList())));
    }

    // Opens Filters > Status, clicks the option the chooser picks, applies the filter and returns the option's name
    private String filterByStatus(java.util.function.Function<List<WebElement>, WebElement> chooser) {
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.FILTER_BUTTON)).click();
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.STATUS_DROPDOWN)).click();

        List<WebElement> statusOptions = wait.until(
                ExpectedConditions.presenceOfAllElementsLocatedBy(AssistantsPageLocators.STATUS_OPTIONS));
        if (statusOptions.isEmpty()) {
            throw new IllegalStateException("No status options found in the Status filter");
        }
        WebElement option = chooser.apply(statusOptions);
        String selectedStatus = option.getText().trim();
        option.click();

        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.APPLY_FILTER_BUTTON)).click();
        pause(3000); // let the filtered list load
        return selectedStatus;
    }

    /** Status text of every listed row (empty when the list shows no rows). */
    public List<String> getListedStatuses() {
        return driver.findElements(AssistantsPageLocators.ROW_STATUS_CELLS).stream()
                .map(e -> e.getText().trim()).toList();
    }

    /** Types into the list's search box and waits for the list to reload. */
    public void searchAssistants(String text) {
        searchFor(text);
    }

    /** Empties the list's search box and waits for the list to reload. */
    public void clearSearch() {
        searchFor("");
    }

    /**
     * True when every listed assistant name contains the text (ignoring case), or when nothing is listed and the
     * no-data message is shown.
     */
    public boolean doListedNamesContain(String text) {
        List<WebElement> names = getAssistantNameCells();
        if (names.isEmpty()) {
            return isNoAssistantMessageDisplayed();
        }
        return names.stream().allMatch(e -> e.getText().toLowerCase().contains(text.toLowerCase()));
    }

    /** Clicks the list's Download button. Returns false when the button is not available. */
    public boolean downloadAssistantList() {
        try {
            wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.DOWNLOAD_BUTTON)).click();
            pause(2000); // let the download start
            return true;
        } catch (org.openqa.selenium.TimeoutException e) {
            return false;
        }
    }

    // ==================== Add New Assistant ====================

    /**
     * Creates an assistant through all wizard steps and submits it for approval.
     * Returns the assistant name used.
     */
    public String createNewAssistant() {
        String name = startNewAssistantWithBasicDetails();
        uploadBrandingImagesAndNext();
        fillContactAndVerificationAndSubmit();
        return name;
    }

    /**
     * Opens Add New and fills the Basic step (operator, random name, category, billing category, description),
     * then moves to Branding. Returns the assistant name used.
     */
    public String startNewAssistantWithBasicDetails() {
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.ADD_NEW_ASSISTANT_BUTTON)).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.ASSISTANT_NAME_INPUT));

        String name = "TestAssistant_" + (10000 + new Random().nextInt(90000));
        selectFirstOption(AssistantsPageLocators.OPERATOR_TYPE_SELECT);
        type(AssistantsPageLocators.ASSISTANT_NAME_INPUT, name);
        selectRandomOption(AssistantsPageLocators.ASSISTANT_CATEGORY_SELECT);
        selectFirstOption(AssistantsPageLocators.BILLING_CATEGORY_SELECT); // options load after the category
        type(AssistantsPageLocators.ASSISTANT_DESCRIPTION_INPUT, "Automated test assistant " + TestUtil.getRandomName(8));
        clickNext();
        System.out.println("Basic details filled for: " + name);
        return name;
    }

    /** Branding step: uploads the cover and icon images (each opens a Crop Image dialog), then moves to Contact. */
    public void uploadBrandingImagesAndNext() {
        uploadAndCrop(AssistantsPageLocators.COVER_IMAGE_UPLOAD, "cover_1440x448.jpg");
        uploadAndCrop(AssistantsPageLocators.ICON_IMAGE_UPLOAD, "icon_224x224.png");
        clickNext();
    }

    /**
     * Contact step, then Verification step (answers + screenshot), then Submit. Waits for the Done step's
     * success message.
     */
    public void fillContactAndVerificationAndSubmit() {
        fillContactDetails(TestUtil.getRandomPhoneNumber(), TestUtil.getRandomUrl());
        clickNext();

        fillVerificationAnswers();
        upload(AssistantsPageLocators.VERIFICATION_SCREENSHOT_UPLOAD, "verification.png");
        confirmUploadIfAsked();
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.SUBMIT_BUTTON)).click();

        // Submit shows a spinner while the assistant is saved - leaving the page before the Done step opens
        // cancels the save, so wait for the success message (saving can take well over the usual wait)
        new WebDriverWait(driver, EDIT_STEP_TIMEOUT)
                .until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.SUCCESS_MESSAGE));
        System.out.println("Assistant submitted for approval");
    }

    /** Searches the list for the assistant and returns the text of its Status cell. */
    public String getAssistantStatus(String assistantName) {
        waitForAssistantInSearch(assistantName);
        return wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.FIRST_ROW_STATUS))
                .getText().trim();
    }

    /** Fills every field of the Contact step (contact person, phone / website / email rows, policy URLs). */
    public void fillContactDetails(String phone, String website) {
        type(AssistantsPageLocators.CONTACT_FULL_NAME, "Test Contact " + TestUtil.getRandomName(4));
        type(AssistantsPageLocators.CONTACT_MOBILE, TestUtil.getRandomPhoneNumber());
        type(AssistantsPageLocators.CONTACT_DESIGNATION, "QA Manager");
        type(AssistantsPageLocators.CONTACT_EMAIL, TestUtil.getRandomEmail());
        List<WebElement> labels = visible(AssistantsPageLocators.DISPLAY_NAME_INPUTS);
        String[] labelValues = { "Call Us", "Visit Us", "Support" }; // phone, website, email rows
        for (int i = 0; i < labels.size() && i < labelValues.length; i++) {
            labels.get(i).clear();
            labels.get(i).sendKeys(labelValues[i]);
        }
        type(AssistantsPageLocators.MOBILE_NUMBER_FIELD, phone);
        type(AssistantsPageLocators.WEBSITE_URL_FIELD, website);
        type(AssistantsPageLocators.EMAIL_ADDRESS_FIELD, TestUtil.getRandomEmail());
        type(AssistantsPageLocators.PRIVACY_URL_FIELD, TestUtil.getRandomUrl() + "/privacy");
        type(AssistantsPageLocators.TERMS_URL_FIELD, TestUtil.getRandomUrl() + "/terms");
    }

    /** Types an answer into every visible rich-text question of the Verification step. */
    public void fillVerificationAnswers() {
        List<WebElement> editors = wait.until(d -> {
            List<WebElement> shown = visible(AssistantsPageLocators.VERIFICATION_TEXT_EDITORS);
            return shown.isEmpty() ? null : shown;
        });
        for (WebElement editor : editors) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", editor);
            editor.click();
            editor.sendKeys("Automated test answer - users opt in through the website sign-up form and receive "
                    + "transactional updates only.");
        }
        System.out.println("Verification answers filled: " + editors.size());
    }

    /**
     * True when the unfiltered list (first page, newest first) shows a row with exactly that name (ignoring case).
     * Uses the unfiltered list rather than the search, which can lag behind a rename and still return the old name.
     */
    public boolean isAssistantListed(String assistantName) {
        searchFor("");
        return driver.findElements(AssistantsPageLocators.FIRST_ASSISTANT_NAME).stream()
                .anyMatch(e -> e.getText().trim().equalsIgnoreCase(assistantName));
    }

    // ==================== View Assistant ====================

    /** Opens the first listed assistant's View page and returns the name the list showed for it. */
    public String openFirstAssistantView() {
        String listedName = getFirstAssistantName();
        WebElement view = wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.FIRST_ROW_VIEW_ICON));
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", view);
        try {
            view.click();
        } catch (org.openqa.selenium.ElementClickInterceptedException e) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", view);
        }
        wait.until(ExpectedConditions.urlContains("/view/"));
        return listedName;
    }

    /** Assistant name shown on the View Assistant page. */
    public String getViewedAssistantName() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.VIEW_ASSISTANT_NAME))
                .getText().trim();
    }

    // ==================== Edit Assistant ====================

    /** Opens the first listed assistant's Edit form from its row menu and waits until the stored values load. */
    public void openEditAssistantForm() {
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.THREE_DOT_MENU)).click();
        // The row menu exists once per row - click the Edit item of the menu that is open
        wait.until(d -> d.findElements(AssistantsPageLocators.EDIT_BUTTON).stream().filter(WebElement::isDisplayed)
                .findFirst().orElse(null)).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.EDIT_ASSISTANT_FORM));
        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.ASSISTANT_NAME_INPUT));
        // The form fills in the stored values a moment after it is shown - anything typed before that is
        // overwritten, so wait until the stored name and contact details are in the fields
        wait.until(d -> !fieldValue(AssistantsPageLocators.ASSISTANT_NAME_INPUT).isEmpty()
                && !fieldValue(AssistantsPageLocators.MOBILE_NUMBER_INPUT).isEmpty());
    }

    /**
     * Replaces the assistant name in the open Edit form with a random one and moves on to the Contact step
     * (Basic -> Branding -> Contact). Returns the new name.
     */
    public String updateAssistantNameAndNext() {
        String randomName = "TestAssistant_" + (10000 + new Random().nextInt(90000));
        WebElement nameInput = wait
                .until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.ASSISTANT_NAME_INPUT));
        nameInput.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        nameInput.sendKeys(randomName);
        // Make sure the new name is what the form holds before moving on
        wait.until(d -> fieldValue(AssistantsPageLocators.ASSISTANT_NAME_INPUT).equals(randomName));
        System.out.println("Assistant name changed in the form to: " + randomName);

        // Branding's Next is ignored until the stored images have loaded into the form - for an assistant created
        // a minute earlier that can take well over the usual wait, so allow longer here
        clickNext(EDIT_STEP_TIMEOUT); // -> Branding (images already set for an existing assistant)
        clickNext(EDIT_STEP_TIMEOUT); // -> Contact
        return randomName;
    }

    /**
     * Replaces the business phone and website on the Contact step and returns true when both new values are
     * shown in the phone preview beside the form.
     */
    public boolean updateMobileAndWebsiteAndCheckPreview(String mobile, String website) {
        WebElement mobileInput = wait
                .until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.MOBILE_NUMBER_INPUT));
        mobileInput.clear();
        mobileInput.sendKeys(mobile);

        WebElement websiteInput = wait
                .until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.BUSINESS_WEBSITE_INPUT));
        websiteInput.clear();
        websiteInput.sendKeys(website);

        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.MOBILE_PREVIEW_SECTION));
        List<WebElement> preview = driver.findElements(AssistantsPageLocators.MOBILE_PREVIEW_SECTION);
        return preview.stream().anyMatch(el -> el.getText().contains(mobile))
                && preview.stream().anyMatch(el -> el.getText().contains(website));
    }

    /** Moves to Verification, clicks Update Assistant and returns to the list. */
    public void saveUpdatedAssistant() {
        clickNext(); // Contact -> Verification
        WebElement update = wait.until(
                ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.UPDATE_ASSISTANT_BUTTON));
        if (!update.isEnabled()) {
            // Verification screenshot missing on this assistant - provide one so the update can be sent
            upload(AssistantsPageLocators.VERIFICATION_SCREENSHOT_UPLOAD, "verification.png");
            confirmUploadIfAsked();
        }
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.UPDATE_ASSISTANT_BUTTON)).click();
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.GOT_IT_BUTTON)).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.FIRST_ASSISTANT_NAME));
    }

    /**
     * Opens the first listed assistant's Edit form (after a search: the assistant found) and returns the values
     * stored for it: "name", "phone" and "website" (read from the form fields, nothing is changed).
     */
    public Map<String, String> readFirstAssistantDetails() {
        openEditAssistantForm(); // waits until the stored values are loaded
        Map<String, String> details = new LinkedHashMap<>();
        details.put("name", fieldValue(AssistantsPageLocators.ASSISTANT_NAME_INPUT));
        details.put("phone", fieldValue(AssistantsPageLocators.MOBILE_NUMBER_INPUT));
        details.put("website", fieldValue(AssistantsPageLocators.BUSINESS_WEBSITE_INPUT));
        return details;
    }

    // ==================== Sign out ====================

    /** Signs out of the RCS portal from the header user menu and waits for the login page. */
    public void logoutFromRCSPortal() {
        WebElement toggle = wait.until(ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.USER_MENU_TOGGLE));
        ((JavascriptExecutor) driver).executeScript("arguments[0].click();", toggle);
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.SIGN_OUT_BUTTON)).click();
        // "Leave the Application?" confirmation
        wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.SIGN_OUT_CONFIRM)).click();
        wait.until(ExpectedConditions.or(
                ExpectedConditions.urlContains("login"),
                ExpectedConditions.visibilityOfElementLocated(AssistantsPageLocators.LOGIN_PAGE)));
    }

    /** True when the browser is on a login page. */
    public boolean isLoggedOut() {
        return driver.getCurrentUrl().contains("login")
                || driver.findElements(AssistantsPageLocators.LOGIN_PAGE).stream().anyMatch(WebElement::isDisplayed);
    }

    // ==================== Wizard helpers ====================

    /** Clicks the current step's Next button once it is enabled and waits for the next step to open. */
    public void clickNext() {
        clickNext(wait);
    }

    /** Same as {@link #clickNext()}, retrying for up to the given time. */
    public void clickNext(Duration timeout) {
        clickNext(new WebDriverWait(driver, timeout));
    }

    private void clickNext(WebDriverWait stepWait) {
        String stepBefore = currentStep();
        // A click made while the previous step is still animating out is ignored - click again until the step moves
        stepWait.until(d -> {
            WebElement next = visible(AssistantsPageLocators.STEPPER_NEXT).stream()
                    .filter(WebElement::isEnabled).findFirst().orElse(null);
            if (next == null) {
                return false;
            }
            ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", next);
            try {
                next.click();
            } catch (org.openqa.selenium.ElementClickInterceptedException e) {
                // The phone preview beside the form can overlap the button at some scroll positions
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", next);
            }
            try {
                new WebDriverWait(driver, Duration.ofSeconds(5)).until(x -> !currentStep().equals(stepBefore));
                return true;
            } catch (org.openqa.selenium.TimeoutException notYet) {
                return false;
            }
        });
    }

    /** Name of the selected wizard step (e.g. "Contact"). */
    public String currentStep() {
        List<WebElement> header = driver.findElements(AssistantsPageLocators.CURRENT_STEP_HEADER);
        return header.isEmpty() ? "" : header.get(0).getText().replaceAll("\\s+", " ").trim();
    }

    /**
     * Uploads an image from src/main/resources/image and completes the dialogs that follow it
     * ("Crop Image" -> Save, "Confirm File Upload" -> Proceed).
     */
    public void uploadAndCrop(By fileInput, String fileName) {
        upload(fileInput, fileName);
        WebElement save = wait.until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.CROP_IMAGE_SAVE_BUTTON));
        save.click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(AssistantsPageLocators.CROP_IMAGE_SAVE_BUTTON));
        confirmUploadIfAsked();
    }

    /** Uploads a file from src/main/resources/image into a (hidden) file input and confirms it if asked. */
    public void upload(By fileInput, String fileName) {
        String path = new File(IMAGE_DIR + fileName).getAbsolutePath();
        driver.findElement(fileInput).sendKeys(path);
    }

    /** Clicks Proceed on the "Confirm File Upload" dialog when it appears (within a few seconds). */
    public void confirmUploadIfAsked() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(5))
                    .until(ExpectedConditions.elementToBeClickable(AssistantsPageLocators.CONFIRM_UPLOAD_PROCEED_BUTTON)).click();
            wait.until(ExpectedConditions.invisibilityOfElementLocated(AssistantsPageLocators.CONFIRM_UPLOAD_PROCEED_BUTTON));
        } catch (org.openqa.selenium.TimeoutException e) {
            // No confirmation asked for this upload
        }
    }

    private void selectFirstOption(By ngSelect) {
        openDropdown(ngSelect).get(0).click();
    }

    private void selectRandomOption(By ngSelect) {
        List<WebElement> options = openDropdown(ngSelect);
        options.get(new Random().nextInt(options.size())).click();
    }

    /** Opens an ng-select (needs a real mouse click) and returns its enabled options. */
    private List<WebElement> openDropdown(By ngSelect) {
        WebElement select = wait.until(ExpectedConditions.visibilityOfElementLocated(ngSelect));
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", select);
        new Actions(driver).moveToElement(select).click().perform();
        return wait.until(d -> {
            List<WebElement> options = visible(AssistantsPageLocators.OPEN_DROPDOWN_OPTIONS);
            return options.isEmpty() ? null : options;
        });
    }

    private void type(By field, String value) {
        WebElement input = wait.until(d -> visible(field).stream().findFirst().orElse(null));
        input.clear();
        input.sendKeys(value);
    }

    // Value of an input even when its wizard step is not the one shown
    private String fieldValue(By field) {
        Object value = ((JavascriptExecutor) driver).executeScript("return arguments[0].value;", driver.findElement(field));
        return value == null ? "" : value.toString().trim();
    }

    private List<WebElement> visible(By locator) {
        return driver.findElements(locator).stream().filter(WebElement::isDisplayed).toList();
    }
}
