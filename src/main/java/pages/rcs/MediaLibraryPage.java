package pages.rcs;

import locators.rcs.MediaLibraryLocators;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import utils.ConfigReader;
import utils.ExtentReportManager;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.EnumMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Page object for the RCS portal Media Library: category tabs (All Files / Documents / Images / Videos), search,
 * date range, pagination, media cards and their Settings menu, and the Upload / Confirm / Delete / Preview dialogs.
 * Also the Media Library flow of RCSMediaLibraryFlowTest: uploads of existing resources under run-unique names
 * ("automl_<run id>_<n>_<step>_<original name>", copies staged under target/media-upload/<run id>), upload rules read
 * from the Upload dialog, search, Last 7 Days, deleting only the files this run uploaded, and the checks of each
 * step (the "...Problems" methods return what is not as expected; empty = as expected).
 *
 * Settings (config.properties, -D or environment): rcs.media.image.files, rcs.media.video.files,
 * rcs.media.document.files, rcs.media.upload.timeout.seconds, rcs.media.max.pages, rcs.media.poll.millis,
 * rcs.media.strict.category.check.
 *
 * Used by RCSMediaLibraryFlowTest.
 */
public class MediaLibraryPage {

    /** "Uploaded On" on a card, e.g. "Dec 21, 2026". */
    public static final DateTimeFormatter CARD_DATE_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("MMM d, yyyy").toFormatter(Locale.ENGLISH);
    /** Each side of the date range input, e.g. "December 15, 2026". */
    public static final DateTimeFormatter DATE_RANGE_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH);
    /** "Created On" / "Uploaded On" in the Media Preview, e.g. "21/12/2026, 09:41:38 am". */
    public static final DateTimeFormatter PREVIEW_TIME_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("dd/MM/yyyy, hh:mm:ss a").toFormatter(Locale.ENGLISH);

    /** One media card as displayed. kind: image / video / document, from the card's thumbnail. */
    public record MediaCard(String name, String uploadedOn, String fileSize, String kind, boolean thumbnailLoaded) {
        public LocalDate uploadedDate() {
            try {
                return LocalDate.parse(uploadedOn.trim(), CARD_DATE_FORMAT);
            } catch (DateTimeParseException e) {
                return null;
            }
        }
    }

    /** State of a category tab. */
    public record TabState(String name, boolean visible, boolean enabled, boolean selected, boolean highlighted,
            String href) {
    }

    /** What the Media Upload dialog states: its "Supported formats ..." lines and the file input's accept list. */
    public record UploadDialogInfo(List<String> formatLines, String accept) {
    }

    /** Outcome of one upload: the confirm step, the toast shown and whether the Media Upload dialog closed. */
    public record UploadOutcome(String fileName, boolean confirmShown, String confirmFileName, String toastType,
            String message, boolean dialogClosed) {
        public boolean success() {
            return "success".equals(toastType);
        }
    }

    /** Outcome of one delete: the confirmation dialog and the toast shown. */
    public record DeleteOutcome(String fileName, boolean dialogShown, String dialogFileName, String toastType,
            String message) {
        public boolean success() {
            return "success".equals(toastType);
        }
    }


    public static final String ALL_FILES = "All Files";
    public static final List<String> EXPECTED_TABS = List.of(ALL_FILES, "Documents", "Images", "Videos");
    public static final String EMPTY_MESSAGE = "No Media Files Are Available Here";

    /** Media categories: their tab, route segment, card kind and config key of the files to upload. */
    public enum Category {
        DOCUMENTS("Documents", "documents", "document", "rcs.media.document.files",
                "src/main/resources/image/pdf.pdf,src/main/resources/campaign_contacts.csv"),
        IMAGES("Images", "images", "image", "rcs.media.image.files",
                "src/main/resources/image/icon_224x224.png,src/main/resources/image/cover_1440x448.jpg"),
        VIDEOS("Videos", "videos", "video", "rcs.media.video.files", "src/main/resources/image/Recording_48.mp4");

        public final String tab;
        public final String route;
        public final String kind;
        final String configKey;
        final String defaultFiles;

        Category(String tab, String route, String kind, String configKey, String defaultFiles) {
            this.tab = tab;
            this.route = route;
            this.kind = kind;
            this.configKey = configKey;
            this.defaultFiles = defaultFiles;
        }

        public static Category ofTab(String tab) {
            for (Category c : values()) {
                if (c.tab.equals(tab)) {
                    return c;
                }
            }
            return null;
        }
    }

    // MIME types of the extensions that can occur in the dialog's accept list / the resources
    private static final Map<String, String> MIME = Map.ofEntries(
            Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"), Map.entry("mp4", "video/mp4"), Map.entry("pdf", "application/pdf"),
            Map.entry("doc", "application/msword"),
            Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            Map.entry("csv", "text/csv"), Map.entry("xls", "application/vnd.ms-excel"),
            Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            Map.entry("txt", "text/plain"));

    /**
     * Upload rules as the Media Upload dialog states them: the formats listed per category, the size limits and
     * the file input's accept list. Nothing is assumed beyond what the dialog shows.
     */
    public record UploadRules(String tab, List<String> lines, String accept, Map<Category, Set<String>> extensions,
            Map<String, Long> maxBytes) {

        /** Extension listed under "Supported formats" (any category). */
        public boolean lists(String ext) {
            return extensions.values().stream().anyMatch(s -> s.contains(ext));
        }

        /** The file input's accept list covers the extension, by ".ext" or by its MIME type. */
        public boolean accepts(String ext) {
            Set<String> tokens = new LinkedHashSet<>();
            for (String t : accept.toLowerCase(Locale.ROOT).split(",")) {
                tokens.add(t.trim());
            }
            return tokens.contains("." + ext) || (MIME.containsKey(ext) && tokens.contains(MIME.get(ext)));
        }

        /** Supported: listed by the dialog, or (e.g. .jpg for "image/jpeg") covered by the input's accept list. */
        public boolean supports(String ext) {
            return lists(ext) || accepts(ext);
        }

        /** Size limit for the extension (".jpg" uses the ".jpeg" limit), or null when the dialog gives none. */
        public Long limitFor(String ext) {
            Long limit = maxBytes.get(ext);
            if (limit == null && ext.equals("jpg")) {
                limit = maxBytes.get("jpeg");
            }
            return limit;
        }

        public Set<String> listed(Category category) {
            return extensions.getOrDefault(category, Set.of());
        }
    }

    /** One upload of an existing resource: the name used, the outcome and how the file is then listed. */
    public record UploadResult(String source, String uploadedName, Category category, String skipReason,
            UploadOutcome outcome, MediaCard listed, Map<String, String> preview, boolean previewImageShown) {
        public boolean uploaded() {
            return outcome != null && outcome.success();
        }
    }

    /** A file of another category uploaded from a category tab. */
    public record NegativeResult(String tab, String source, String uploadedName, Category fileCategory,
            boolean listedByTab, boolean acceptedByPicker, List<String> tabFormatLines, UploadOutcome outcome,
            boolean listedInTab) {
        /** The app refused the file (no success toast). A file it stored anyway is removed by TC_09 (run prefix). */
        public boolean rejected() {
            return outcome == null || !outcome.success();
        }
    }

    public record TabCheck(String tab, TabState before, TabState after, String url, boolean listingShown,
            boolean emptyShown, List<MediaCard> cards, List<String> wrongKind) {
    }

    public record SearchResult(String tab, String term, List<String> names, boolean emptyShown, String emptyMessage) {
    }

    public record DateFilterResult(String zone, LocalDate today, LocalDate shownFrom, LocalDate shownTo,
            List<MediaCard> cards, List<String> outside, List<String> undated, boolean emptyShown,
            UploadResult newUpload, boolean newFileListed) {
    }

    public record DeleteResult(String name, Category category, DeleteOutcome outcome, boolean goneFromAllFiles,
            boolean goneFromCategory) {
        public boolean deleted() {
            return outcome != null && outcome.success() && goneFromAllFiles && goneFromCategory;
        }
    }

    private final WebDriver driver;
    private final WebDriverWait wait;
    private final Duration timeout;
    private final long pollMillis;

    // Files this run uploads: run-unique names, staged under target/media-upload/<run id>
    private final String runId;
    private final String prefix;
    private final Path stagingDir;
    private final AtomicInteger sequence = new AtomicInteger();
    /** Files this run uploaded and the app stored (name -> category), in upload order. */
    private final Map<String, Category> uploaded = new LinkedHashMap<>();
    /** Upload rules per tab, read once from the Upload dialog. */
    private final Map<String, UploadRules> rulesByTab = new LinkedHashMap<>();
    private String mediaLibraryUrl;

    public MediaLibraryPage(WebDriver driver) {
        this.driver = driver;
        // Same timeouts as the other RCS page objects - staging can be slow to render
        int seconds = base.DriverFactory.isHeadlessModeEnabled() ? 45 : 30;
        this.timeout = Duration.ofSeconds(seconds);
        this.wait = new WebDriverWait(driver, timeout);
        this.wait.ignoring(StaleElementReferenceException.class);
        this.pollMillis = configuredPollMillis();
        this.runId = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"))
                + ThreadLocalRandom.current().nextInt(10, 100);
        this.prefix = "automl_" + runId + "_";
        this.stagingDir = Paths.get("target", "media-upload", runId);
    }

    // ==================== Navigation ====================

    /** Whether the side menu shows the Media Library entry. */
    public boolean isMediaLibraryMenuVisible() {
        try {
            return wait.until(ExpectedConditions.visibilityOfElementLocated(MediaLibraryLocators.MEDIA_LIBRARY_MENU))
                    .isDisplayed();
        } catch (TimeoutException e) {
            return false;
        }
    }

    /**
     * Opens Media Library from the RCS portal side menu (or its route when the menu cannot be clicked), waits for
     * the page and its list, remembers the URL and returns it.
     */
    public String navigateToMediaLibrary() {
        ExtentReportManager.logStep("Navigate to Media Library");
        try {
            WebElement menu = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.MEDIA_LIBRARY_MENU));
            jsScrollIntoView(menu);
            menu.click();
            new WebDriverWait(driver, Duration.ofSeconds(15)).until(ExpectedConditions.urlContains("/media/"));
        } catch (TimeoutException | ElementClickInterceptedException e) {
            // Route: /rcs/cst/<service id>/media/all - same base as the current portal page
            String url = driver.getCurrentUrl().split("\\?")[0];
            int cst = url.indexOf("/cst/");
            if (cst < 0) {
                throw e;
            }
            int end = url.indexOf('/', cst + 5);
            driver.navigate().to((end < 0 ? url : url.substring(0, end)) + "/media/all");
        }
        waitForPageLoaded();
        mediaLibraryUrl = driver.getCurrentUrl();
        ExtentReportManager.logPass("Media Library opened: " + mediaLibraryUrl);
        return mediaLibraryUrl;
    }

    /** True once the Media Library has been reached in this run. */
    public boolean isMediaLibraryReachable() {
        return mediaLibraryUrl != null;
    }

    public void waitForPageLoaded() {
        wait.until(ExpectedConditions.urlContains("/media/"));
        wait.until(d -> "Media Library".equals(getHeadingText()));
        waitForListSettled();
    }

    public boolean isOnMediaLibrary() {
        return driver.getCurrentUrl().contains("/media/") && "Media Library".equals(getHeadingText());
    }

    public String getHeadingText() {
        List<WebElement> heading = driver.findElements(MediaLibraryLocators.PAGE_HEADING);
        return heading.isEmpty() ? "" : textContent(heading.get(0));
    }

    /** The media listing section is shown: cards, or the "No Media Files Are Available Here" message. */
    public boolean isListingDisplayed() {
        String state = listState();
        return !state.startsWith("0|") || state.endsWith("|true");
    }

    // ==================== Category tabs ====================

    public List<String> getTabNames() {
        List<String> names = new ArrayList<>();
        for (WebElement tab : driver.findElements(MediaLibraryLocators.CATEGORY_TABS)) {
            names.add(textContent(tab));
        }
        return names;
    }

    public TabState getTabState(String name) {
        List<WebElement> tabs = driver.findElements(MediaLibraryLocators.categoryTab(name));
        if (tabs.isEmpty()) {
            return new TabState(name, false, false, false, false, "");
        }
        WebElement tab = tabs.get(0);
        String cls = String.valueOf(tab.getAttribute("class"));
        return new TabState(name, tab.isDisplayed(), !"true".equals(tab.getAttribute("aria-disabled")),
                "true".equals(tab.getAttribute("aria-selected")), cls.contains("mdc-tab--active"),
                String.valueOf(tab.getAttribute("href")));
    }

    public String getSelectedTabName() {
        List<WebElement> tab = driver.findElements(MediaLibraryLocators.SELECTED_TAB);
        return tab.isEmpty() ? "" : textContent(tab.get(0));
    }

    /** Clicks a category tab and waits until it is selected, its route is shown and the list has settled. */
    public void openTab(String name) {
        if (name.equals(getSelectedTabName())) {
            return;
        }
        WebElement tab = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.categoryTab(name)));
        jsScrollIntoView(tab);
        tab.click();
        wait.until(d -> name.equals(getSelectedTabName()));
        waitForListSettled();
    }

    // ==================== List ====================

    /**
     * The list reloads after a tab change, search, date range or upload. Waits until it shows cards or the empty
     * message and stays unchanged for two polls (rcs.media.poll.millis apart).
     */
    public void waitForListSettled() {
        pause(pollMillis);
        final String[] last = { "" };
        final int[] stable = { 0 };
        try {
            new WebDriverWait(driver, timeout).pollingEvery(Duration.ofMillis(pollMillis)).until(d -> {
                String state = listState();
                boolean loaded = !state.startsWith("0|") || state.endsWith("|true");
                if (loaded && state.equals(last[0])) {
                    stable[0]++;
                } else {
                    stable[0] = 0;
                }
                last[0] = state;
                return stable[0] >= 2;
            });
        } catch (TimeoutException e) {
            // Leave it to the caller's checks to report what is shown
        }
    }

    // "cards|names|empty message shown", read in one script call
    private String listState() {
        Object state = js().executeScript(
                "var cards = [...document.querySelectorAll('button.card h6.card-title')].filter(e => e.offsetParent);"
                        + "var empty = [...document.querySelectorAll('.empty_template h4')].some(e => e.offsetParent);"
                        + "return cards.length + '|' + cards.map(e => e.innerText.trim()).join('#') + '|' + empty;");
        return state == null ? "" : state.toString();
    }

    public boolean isEmptyMessageDisplayed() {
        return listState().endsWith("|true");
    }

    public String getEmptyMessage() {
        for (WebElement message : driver.findElements(MediaLibraryLocators.EMPTY_MESSAGE)) {
            if (message.isDisplayed()) {
                return textContent(message);
            }
        }
        return "";
    }

    /** Cards on the current page, read in one script call. */
    @SuppressWarnings("unchecked")
    public List<MediaCard> getCards() {
        Object raw = js().executeScript(
                "return [...document.querySelectorAll('button.card')].filter(c => c.offsetParent).map(c => {"
                        + " var t = c.querySelector('h6.card-title'); var img = c.querySelector('.card-body img');"
                        + " var src = img ? (img.getAttribute('src') || '') : '';"
                        + " var kind = c.querySelector('pdf-viewer') ? 'document' : src.indexOf('video_placeholder') >= 0 ? 'video'"
                        + "   : (src === '' || src.indexOf('/img/svg/') >= 0 || src.endsWith('.svg')) ? 'document' : 'image';"
                        + " var spans = [...c.querySelectorAll('.card-footer span')].map(s => s.innerText.replace(/\\s+/g, ' ').trim());"
                        + " var value = l => { var s = spans.find(x => x.startsWith(l)); return s ? s.substring(l.length).trim() : ''; };"
                        + " var loaded = kind !== 'image' || (img.complete && img.naturalWidth > 0);"
                        + " return [t ? t.innerText.trim() : '', value('Uploaded On:'), value('File Size:'), kind, loaded];"
                        + "});");
        List<MediaCard> cards = new ArrayList<>();
        if (raw instanceof List) {
            for (Object item : (List<Object>) raw) {
                List<Object> c = (List<Object>) item;
                cards.add(new MediaCard(str(c.get(0)), str(c.get(1)), str(c.get(2)), str(c.get(3)),
                        Boolean.TRUE.equals(c.get(4))));
            }
        }
        return cards;
    }

    public List<String> getCardNames() {
        List<String> names = new ArrayList<>();
        getCards().forEach(c -> names.add(c.name()));
        return names;
    }

    public MediaCard findCard(String fileName) {
        return getCards().stream().filter(c -> c.name().equals(fileName)).findFirst().orElse(null);
    }

    /** Waits (up to the page timeout) for an image card's thumbnail to load. */
    public boolean waitForThumbnailLoaded(String fileName) {
        try {
            return new WebDriverWait(driver, timeout).pollingEvery(Duration.ofMillis(pollMillis)).until(d -> {
                MediaCard card = findCard(fileName);
                return card != null && card.thumbnailLoaded();
            });
        } catch (TimeoutException e) {
            return false;
        }
    }

    // ==================== Search ====================

    /** Types into Search By Name (replacing any text) and waits for the list. */
    public void search(String text) {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.SEARCH_INPUT));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        input.sendKeys(text);
        waitForListSettled();
    }

    /** Clears Search By Name with the keyboard (so the app sees the change) and waits for the list. */
    public void clearSearch() {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.SEARCH_INPUT));
        if (getSearchValue().isEmpty()) {
            return;
        }
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        waitForListSettled();
    }

    public String getSearchValue() {
        List<WebElement> input = driver.findElements(MediaLibraryLocators.SEARCH_INPUT);
        return input.isEmpty() ? "" : str(js().executeScript("return arguments[0].value;", input.get(0))).trim();
    }

    // ==================== Date range ====================

    /** Picks a preset range (e.g. "Last 7 Days") from the date range input and waits for the list. */
    public void selectDateRange(String option) {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.DATE_RANGE_INPUT));
        jsScrollIntoView(input);
        input.click();
        wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.dateRangeOption(option))).click();
        wait.until(d -> !getDateRangeText().isEmpty());
        waitForListSettled();
    }

    /** Text of the date range input, e.g. "December 15, 2026 - December 21, 2026" (empty when none). */
    public String getDateRangeText() {
        List<WebElement> input = driver.findElements(MediaLibraryLocators.DATE_RANGE_INPUT);
        return input.isEmpty() ? "" : str(js().executeScript("return arguments[0].value;", input.get(0))).trim();
    }

    /** Start and end date of the range shown in the date input, or null when it cannot be read. */
    public LocalDate[] getSelectedDateRange() {
        String[] parts = getDateRangeText().split("\\s+-\\s+");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new LocalDate[] { LocalDate.parse(parts[0].trim(), DATE_RANGE_FORMAT),
                    LocalDate.parse(parts[1].trim(), DATE_RANGE_FORMAT) };
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Time zone the browser renders dates in (IANA id, e.g. "Asia/Calcutta"). */
    public String getBrowserTimeZone() {
        return str(js().executeScript("return Intl.DateTimeFormat().resolvedOptions().timeZone;"));
    }

    // ==================== Pagination ====================

    public boolean hasNextPage() {
        List<WebElement> next = driver.findElements(MediaLibraryLocators.PAGINATION_NEXT);
        return !next.isEmpty() && next.get(0).isDisplayed()
                && !String.valueOf(next.get(0).getAttribute("class")).contains("disabled");
    }

    public void goToNextPage() {
        WebElement link = driver.findElement(MediaLibraryLocators.PAGINATION_NEXT).findElement(By.tagName("a"));
        jsScrollIntoView(link);
        jsClick(link);
        waitForListSettled();
    }

    /** Back to page 1 when another page is shown. */
    public void goToFirstPage() {
        List<WebElement> first = driver.findElements(MediaLibraryLocators.PAGINATION_FIRST_PAGE);
        if (!first.isEmpty() && first.get(0).isDisplayed()
                && !String.valueOf(first.get(0).findElement(By.xpath("..")).getAttribute("class")).contains("active")) {
            jsClick(first.get(0));
            waitForListSettled();
        }
    }

    /** Cards of every page (at most maxPages), then back to page 1. */
    public List<MediaCard> getCardsOfAllPages(int maxPages) {
        List<MediaCard> cards = new ArrayList<>(getCards());
        for (int page = 1; page < maxPages && hasNextPage(); page++) {
            goToNextPage();
            cards.addAll(getCards());
        }
        goToFirstPage();
        return cards;
    }

    // ==================== Upload ====================

    public boolean isUploadButtonDisplayed() {
        List<WebElement> button = driver.findElements(MediaLibraryLocators.UPLOAD_MEDIA);
        return !button.isEmpty() && button.get(0).isDisplayed();
    }

    public boolean isUploadButtonEnabled() {
        List<WebElement> button = driver.findElements(MediaLibraryLocators.UPLOAD_MEDIA);
        return !button.isEmpty() && button.get(0).isEnabled();
    }

    /** Clicks Upload Media and waits for the Media Upload dialog with its file input. */
    public void openUploadDialog() {
        if (isUploadDialogOpen()) {
            return;
        }
        WebElement button = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.UPLOAD_MEDIA));
        jsScrollIntoView(button);
        button.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(MediaLibraryLocators.UPLOAD_DIALOG));
        wait.until(ExpectedConditions.presenceOfElementLocated(MediaLibraryLocators.UPLOAD_DIALOG_FILE_INPUT));
    }

    public boolean isUploadDialogOpen() {
        return isDisplayed(MediaLibraryLocators.UPLOAD_DIALOG);
    }

    /** "Supported formats ..." lines and accept list of the open Media Upload dialog. */
    public UploadDialogInfo readUploadDialog() {
        List<String> lines = new ArrayList<>();
        for (WebElement line : driver.findElements(MediaLibraryLocators.UPLOAD_DIALOG_FORMAT_LINES)) {
            String text = textContent(line).replaceAll("\\s+", " ").trim();
            if (!text.isEmpty()) {
                lines.add(text);
            }
        }
        String accept = driver.findElement(MediaLibraryLocators.UPLOAD_DIALOG_FILE_INPUT).getAttribute("accept");
        return new UploadDialogInfo(lines, accept == null ? "" : accept);
    }

    public void closeUploadDialog() {
        List<WebElement> close = driver.findElements(MediaLibraryLocators.UPLOAD_DIALOG_CLOSE);
        if (!close.isEmpty() && close.get(0).isDisplayed()) {
            jsClick(close.get(0));
            new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> !isUploadDialogOpen());
        }
    }

    /**
     * Uploads one file through the Media Upload dialog: selects it, confirms "Proceed" and waits for the toast the
     * upload produces (success "File uploaded successfully" or a warning such as "Invalid file type"). The file
     * picker is not used: the path is given to the dialog's file input. When the dialog stays open (rejected
     * file) it is closed again.
     */
    public UploadOutcome uploadFile(File file, Duration uploadTimeout) {
        openUploadDialog();
        markToastsSeen();
        driver.findElement(MediaLibraryLocators.UPLOAD_DIALOG_FILE_INPUT).sendKeys(file.getAbsolutePath());

        // Either the confirm step or a toast (a rejected file may be refused before the confirm step)
        // (a String result: WebDriverWait keeps polling on Boolean.FALSE)
        boolean confirmShown;
        try {
            confirmShown = "confirm".equals(new WebDriverWait(driver, Duration.ofSeconds(15))
                    .pollingEvery(Duration.ofMillis(200))
                    .until(d -> isDisplayed(MediaLibraryLocators.CONFIRM_UPLOAD_DIALOG) ? "confirm"
                            : newToast() != null ? "toast" : null));
        } catch (TimeoutException e) {
            confirmShown = false;
        }
        String confirmName = "";
        if (confirmShown) {
            confirmName = textContent(driver.findElement(MediaLibraryLocators.CONFIRM_UPLOAD_FILE_NAME));
            jsClick(driver.findElement(MediaLibraryLocators.CONFIRM_UPLOAD_PROCEED));
        }

        String[] toast = waitForNewToast(uploadTimeout);
        boolean closed;
        try {
            closed = new WebDriverWait(driver, Duration.ofSeconds(toast != null && "success".equals(toast[0]) ? 15 : 3))
                    .until(d -> !isUploadDialogOpen());
        } catch (TimeoutException e) {
            closed = false;
        }
        if (!closed) {
            closeUploadDialog();
        }
        waitForListSettled();
        return new UploadOutcome(file.getName(), confirmShown, confirmName, toast == null ? "" : toast[0],
                toast == null ? "" : toast[1], closed);
    }

    // ==================== Settings menu / delete ====================

    /** Opens a card's Settings menu (three dots) and returns its items; the menu is closed again. */
    public List<String> getSettingsMenuItems(String fileName) {
        openSettingsMenu(fileName);
        List<String> items = new ArrayList<>();
        for (WebElement item : driver.findElements(By.cssSelector(".mat-mdc-menu-panel a.dropdown-item"))) {
            if (item.isDisplayed()) {
                items.add(textContent(item));
            }
        }
        closeOpenMenu();
        return items;
    }

    private void openSettingsMenu(String fileName) {
        WebElement settings = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.cardSettings(fileName)));
        jsScrollIntoView(settings);
        settings.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".mat-mdc-menu-panel")));
    }

    private void closeOpenMenu() {
        List<WebElement> backdrop = driver.findElements(MediaLibraryLocators.OPEN_MENU_BACKDROP);
        if (!backdrop.isEmpty()) {
            jsClick(backdrop.get(0));
        }
    }

    /**
     * Deletes a listed file through its Settings menu. The confirmation dialog must name this file; otherwise it is
     * cancelled and nothing is deleted.
     */
    public DeleteOutcome deleteFile(String fileName) {
        openSettingsMenu(fileName);
        wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.settingsMenuItem("Delete"))).click();
        boolean dialog;
        try {
            dialog = new WebDriverWait(driver, Duration.ofSeconds(10))
                    .until(ExpectedConditions.visibilityOfElementLocated(MediaLibraryLocators.DELETE_DIALOG)) != null;
        } catch (TimeoutException e) {
            dialog = false;
        }
        if (!dialog) {
            return new DeleteOutcome(fileName, false, "", "", "Delete confirmation was not shown");
        }
        String named = textContent(driver.findElement(MediaLibraryLocators.DELETE_DIALOG_FILE_NAME));
        if (!fileName.equals(named)) {
            jsClick(driver.findElement(MediaLibraryLocators.DELETE_DIALOG_CANCEL));
            return new DeleteOutcome(fileName, true, named, "", "Dialog named another file - cancelled");
        }
        markToastsSeen();
        jsClick(driver.findElement(MediaLibraryLocators.DELETE_DIALOG_CONFIRM));
        String[] toast = waitForNewToast(timeout);
        new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> !isDisplayed(MediaLibraryLocators.DELETE_DIALOG));
        waitForListSettled();
        return new DeleteOutcome(fileName, true, named, toast == null ? "" : toast[0], toast == null ? "" : toast[1]);
    }

    // ==================== Preview ====================

    /** Clicks the card and reads the Media Preview details (Full Name, File Size, File Type, Mime Type, ...). */
    public Map<String, String> openPreview(String fileName) {
        WebElement title = wait.until(ExpectedConditions.elementToBeClickable(MediaLibraryLocators.cardTitle(fileName)));
        jsScrollIntoView(title);
        title.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(MediaLibraryLocators.PREVIEW_DIALOG));
        // The details are filled in once the file's data has loaded
        wait.until(d -> !readPreviewDetails().getOrDefault("Full Name", "").isEmpty());
        return readPreviewDetails();
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> readPreviewDetails() {
        Object raw = js().executeScript(
                "var m = [...document.querySelectorAll('.modal-content')].find(e => e.querySelector('h4') && e.querySelector('h4').innerText.trim() === 'Media Preview');"
                        + "if (!m) return [];"
                        + "return [...m.querySelectorAll('dl dt')].map(dt => { var v = dt.nextElementSibling;"
                        + " while (v && v.innerText.trim() === ':') v = v.nextElementSibling;"
                        + " return [dt.innerText.trim(), v ? v.innerText.trim() : '']; });");
        Map<String, String> details = new LinkedHashMap<>();
        if (raw instanceof List) {
            for (Object pair : (List<Object>) raw) {
                List<Object> p = (List<Object>) pair;
                details.put(str(p.get(0)), str(p.get(1)));
            }
        }
        return details;
    }

    /** Whether the open Media Preview shows the image (loaded, with a size). */
    public boolean isPreviewImageDisplayed() {
        try {
            return new WebDriverWait(driver, timeout).pollingEvery(Duration.ofMillis(pollMillis)).until(d -> {
                List<WebElement> img = d.findElements(MediaLibraryLocators.PREVIEW_IMAGE);
                return !img.isEmpty() && Boolean.TRUE.equals(js().executeScript(
                        "return arguments[0].complete && arguments[0].naturalWidth > 0;", img.get(0)));
            });
        } catch (TimeoutException e) {
            return false;
        }
    }

    public void closePreview() {
        List<WebElement> close = driver.findElements(MediaLibraryLocators.PREVIEW_CLOSE);
        if (!close.isEmpty()) {
            jsClick(close.get(0));
            new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> !isDisplayed(MediaLibraryLocators.PREVIEW_DIALOG));
        }
    }

    /** Parses a Media Preview time ("21/12/2026, 09:41:38 am"), or null. */
    public static LocalDateTime parsePreviewTime(String text) {
        try {
            return LocalDateTime.parse(text.trim(), PREVIEW_TIME_FORMAT);
        } catch (DateTimeParseException | NullPointerException e) {
            return null;
        }
    }

    // ==================== Toasts ====================

    // Toasts already on screen are marked, so the next one found is the result of the action that follows
    private void markToastsSeen() {
        js().executeScript("document.querySelectorAll('.alert-wrapper .alert').forEach(a => a.setAttribute('data-seen', '1'));");
    }

    /** [type, text] of a toast shown after markToastsSeen, or null. type: success / warning / error / info. */
    @SuppressWarnings("unchecked")
    private String[] newToast() {
        Object raw = js().executeScript(
                "var a = [...document.querySelectorAll('.alert-wrapper .alert')].find(e => !e.hasAttribute('data-seen') && e.innerText.trim());"
                        + "if (!a) return null; var m = (a.className.match(/alert-(success|warning|error|danger|info)/) || [])[1] || '';"
                        + "return [m === 'danger' ? 'error' : m, a.innerText.replace(/\\s+/g, ' ').trim()];");
        if (raw instanceof List) {
            List<Object> t = (List<Object>) raw;
            return new String[] { str(t.get(0)), str(t.get(1)) };
        }
        return null;
    }

    private String[] waitForNewToast(Duration within) {
        try {
            return new WebDriverWait(driver, within).pollingEvery(Duration.ofMillis(200)).until(d -> newToast());
        } catch (TimeoutException e) {
            return null;
        }
    }

    // ==================== Run data (files uploaded by this run) ====================

    /** Name prefix of every file this run uploads (a partial name for search). */
    public String getRunPrefix() {
        return prefix;
    }

    /** Files uploaded by this run and still present (name -> category). */
    public Map<String, Category> getUploaded() {
        return new LinkedHashMap<>(uploaded);
    }

    public List<String> uploadedNames(Category category) {
        List<String> names = new ArrayList<>();
        uploaded.forEach((name, c) -> {
            if (c == category) {
                names.add(name);
            }
        });
        return names;
    }



    /** Back on the Media Library (side menu when elsewhere), on the given tab, with no search text. */
    public void showTab(String tab) {
        if (!isOnMediaLibrary()) {
            navigateToMediaLibrary();
        }
        openTab(tab);
        clearSearch();
    }

    /** Checks one category tab: shown, enabled, selected after the click, its route and its listing. */
    public TabCheck checkTab(String tab) {
        ExtentReportManager.logStep("Check tab: " + tab);
        if (!isOnMediaLibrary()) {
            navigateToMediaLibrary();
        }
        clearSearch();
        TabState before = getTabState(tab);
        openTab(tab);
        TabState after = getTabState(tab);
        List<MediaCard> cards = getCards();
        List<String> wrongKind = new ArrayList<>();
        Category category = Category.ofTab(tab);
        if (category != null) {
            for (MediaCard card : cards) {
                if (!category.kind.equals(card.kind())) {
                    wrongKind.add(card.name() + " (" + card.kind() + ")");
                }
            }
        }
        ExtentReportManager.logInfo(tab + ": " + cards.size() + " card(s) on page 1 " + names(cards));
        return new TabCheck(tab, before, after, driver.getCurrentUrl(), isListingDisplayed(),
                isEmptyMessageDisplayed(), cards, wrongKind);
    }

    // ==================== Upload rules ====================

    /**
     * Opens the tab and returns its upload rules. The Upload dialog is read (opened, read, closed) only the first time
     * per tab in a run; later calls reuse what it stated.
     */
    public UploadRules readUploadRules(String tab) {
        showTab(tab);
        UploadRules cached = rulesByTab.get(tab);
        if (cached != null) {
            return cached;
        }
        openUploadDialog();
        UploadDialogInfo info = readUploadDialog();
        closeUploadDialog();
        UploadRules rules = parseRules(tab, info);
        ExtentReportManager.logInfo("Upload dialog on " + tab + ": " + info.formatLines() + " | accept: " + info.accept()
                + " | parsed formats " + rules.extensions() + ", limits (bytes) " + rules.maxBytes());
        rulesByTab.put(tab, rules);
        return rules;
    }

    static UploadRules parseRules(String tab, UploadDialogInfo info) {
        Map<Category, Set<String>> extensions = new EnumMap<>(Category.class);
        Map<String, Long> maxBytes = new LinkedHashMap<>();
        Pattern ext = Pattern.compile("\\.([a-z0-9]+)");
        Pattern perExtension = Pattern.compile("((?:\\.[a-z0-9]+\\s*(?:&|,|and)?\\s*)+):\\s*([\\d.]+)\\s*(kb|mb|gb)");
        Pattern anySize = Pattern.compile("([\\d.]+)\\s*(kb|mb|gb)");
        for (String line : info.formatLines()) {
            String lower = line.toLowerCase(Locale.ROOT);
            Category category = lower.contains("for image") ? Category.IMAGES
                    : lower.contains("for video") ? Category.VIDEOS
                    : lower.contains("for document") ? Category.DOCUMENTS : Category.ofTab(tab);
            if (category == null || !lower.contains("supported format")) {
                continue;
            }
            int max = lower.indexOf("maximum");
            String formats = max < 0 ? lower : lower.substring(0, max);
            String limits = max < 0 ? "" : lower.substring(max);
            Set<String> listed = extensions.computeIfAbsent(category, c -> new LinkedHashSet<>());
            Matcher m = ext.matcher(formats);
            while (m.find()) {
                listed.add(m.group(1));
            }
            Matcher p = perExtension.matcher(limits);
            boolean perExt = false;
            while (p.find()) {
                perExt = true;
                long bytes = bytes(p.group(2), p.group(3));
                Matcher e = ext.matcher(p.group(1));
                while (e.find()) {
                    maxBytes.put(e.group(1), bytes);
                }
            }
            if (!perExt) {
                Matcher s = anySize.matcher(limits);
                if (s.find()) {
                    long bytes = bytes(s.group(1), s.group(2));
                    listed.forEach(x -> maxBytes.putIfAbsent(x, bytes));
                }
            }
        }
        return new UploadRules(tab, info.formatLines(), info.accept(), extensions, maxBytes);
    }

    // Decimal units, so a file at the limit is never treated as allowed when the app counts in 1024s
    private static long bytes(String number, String unit) {
        double n = Double.parseDouble(number);
        long factor = switch (unit) {
            case "kb" -> 1000L;
            case "mb" -> 1000L * 1000L;
            default -> 1000L * 1000L * 1000L;
        };
        return (long) (n * factor);
    }

    // ==================== Upload ====================

    /** Resources configured for the category (paths relative to the project folder). */
    public static List<File> resourceFiles(Category category) {
        String value = ConfigReader.get(category.configKey);
        if (value == null || value.isBlank()) {
            value = category.defaultFiles;
        }
        List<File> files = new ArrayList<>();
        for (String path : value.split(",")) {
            if (!path.isBlank()) {
                files.add(Paths.get(path.trim()).toAbsolutePath().toFile());
            }
        }
        return files;
    }

    /** Category of a file by its extension's MIME type (image/..., video/..., anything else is a document). */
    public static Category categoryOf(String fileName) {
        String mime = MIME.getOrDefault(extension(fileName), "");
        return mime.startsWith("image/") ? Category.IMAGES : mime.startsWith("video/") ? Category.VIDEOS : Category.DOCUMENTS;
    }

    public static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Uploads every configured resource of the categories from the tab, one file at a time: only formats the
     * tab's Upload dialog supports and within its size limit. Each stored file is then searched in the tab,
     * and its card and Media Preview are read.
     */
    public List<UploadResult> uploadResources(String tab, String step, List<Category> categories) throws IOException {
        UploadRules rules = readUploadRules(tab);
        List<UploadResult> results = new ArrayList<>();
        for (Category category : categories) {
            for (File source : resourceFiles(category)) {
                results.add(uploadOne(tab, step, source, category, rules));
            }
        }
        return results;
    }

    /** Uploads only the first configured resource of the category from the tab (every format is covered by TC_03). */
    public List<UploadResult> uploadFirstResource(String tab, String step, Category category) throws IOException {
        UploadRules rules = readUploadRules(tab);
        return List.of(uploadOne(tab, step, resourceFiles(category).get(0), category, rules));
    }

    private UploadResult uploadOne(String tab, String step, File source, Category category, UploadRules rules)
            throws IOException {
        String ext = extension(source.getName());
        if (!source.isFile()) {
            ExtentReportManager.logWarning("Resource not found, not uploaded: " + source);
            return new UploadResult(source.getName(), null, category, "resource file not found", null, null, Map.of(), false);
        }
        if (!rules.supports(ext)) {
            ExtentReportManager.logWarning(source.getName() + ": '." + ext + "' is not supported by the Upload dialog on "
                    + tab + " - not uploaded");
            return new UploadResult(source.getName(), null, category, "format not supported by the dialog", null, null,
                    Map.of(), false);
        }
        if (!rules.lists(ext)) {
            ExtentReportManager.logInfo(source.getName() + ": '." + ext + "' is not listed in the dialog text, but the file"
                    + " input accepts it (" + MIME.get(ext) + ")");
        }
        Long limit = rules.limitFor(ext);
        if (limit != null && source.length() > limit) {
            ExtentReportManager.logWarning(source.getName() + " (" + source.length() + " bytes) is over the '." + ext
                    + "' limit of " + limit + " bytes - not uploaded");
            return new UploadResult(source.getName(), null, category, "over the size limit", null, null, Map.of(), false);
        }

        File staged = stage(source, step);
        ExtentReportManager.logStep("Upload " + staged.getName() + " (" + source.getName() + ", " + source.length()
                + " bytes) from " + tab);
        UploadOutcome outcome = uploadFile(staged, uploadTimeout());
        ExtentReportManager.logInfo("Upload of " + staged.getName() + ": confirm shown=" + outcome.confirmShown()
                + " (" + outcome.confirmFileName() + "), toast [" + outcome.toastType() + "] '" + outcome.message()
                + "', dialog closed=" + outcome.dialogClosed());

        MediaCard card = findListed(staged.getName());
        if (outcome.success() || card != null) {
            uploaded.put(staged.getName(), category); // stored: remembered for search and clean-up
        }
        Map<String, String> preview = Map.of();
        boolean imageShown = false;
        if (card != null) {
            if ("image".equals(card.kind())) {
                waitForThumbnailLoaded(staged.getName());
                card = findCard(staged.getName());
            }
            preview = openPreview(staged.getName());
            imageShown = category == Category.IMAGES && isPreviewImageDisplayed();
            closePreview();
            ExtentReportManager.logInfo("Listed in " + tab + ": " + card + " | preview " + preview);
        }
        clearSearch();
        return new UploadResult(source.getName(), staged.getName(), category, null, outcome, card, preview, imageShown);
    }

    /** Searches the exact name in the current tab and returns its card, or null. */
    private MediaCard findInTab(String name) {
        search(name);
        return findCard(name);
    }

    /**
     * Card of a file just uploaded: the list refreshes after an upload and shows the newest file first, so it is
     * read from the list as shown; searched only when it is not there.
     */
    private MediaCard findListed(String name) {
        MediaCard card = findCard(name);
        return card != null ? card : findInTab(name);
    }

    /** Copy of the resource under a run-unique name (the original resource is never changed). */
    private File stage(File source, String step) throws IOException {
        Files.createDirectories(stagingDir);
        String name = prefix + String.format("%02d", sequence.incrementAndGet()) + "_" + step + "_" + source.getName();
        Path target = stagingDir.resolve(name);
        Files.copy(source.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
        return target.toAbsolutePath().toFile();
    }

    /**
     * Uploads a file of a type no tab supports (a small .txt written at run time) from All Files. Expected: the
     * app refuses it ("Invalid file type") and nothing is listed.
     */
    public UploadResult uploadUnsupportedFile() throws IOException {
        showTab(ALL_FILES);
        Files.createDirectories(stagingDir);
        File source = stagingDir.resolve("unsupported.txt").toFile();
        Files.writeString(source.toPath(), "RCS Media Library automation - unsupported file type check",
                StandardCharsets.UTF_8);
        File staged = stage(source, "unsupported");
        ExtentReportManager.logStep("Upload an unsupported file type: " + staged.getName());
        UploadOutcome outcome = uploadFile(staged, uploadTimeout());
        MediaCard card = findListed(staged.getName());
        if (outcome.success() || card != null) {
            uploaded.put(staged.getName(), Category.DOCUMENTS); // stored after all: clean it up later
        }
        clearSearch();
        ExtentReportManager.logInfo("Unsupported upload: toast [" + outcome.toastType() + "] '" + outcome.message()
                + "', listed=" + (card != null));
        return new UploadResult(source.getName(), staged.getName(), Category.DOCUMENTS, null, outcome, card, Map.of(), false);
    }

    /**
     * Uploads a file of another category from a category tab (the file path is given to the input directly, so
     * the browser's file-type filter is not involved). Reads what the tab's dialog allows, the outcome and whether
     * the file shows in this tab (the refreshed list shows the newest file first, so page 1 is checked as shown).
     */
    public NegativeResult uploadToWrongTab(Category tabCategory, File source) throws IOException {
        UploadRules rules = readUploadRules(tabCategory.tab);
        String ext = extension(source.getName());
        File staged = stage(source, "neg_" + tabCategory.route);
        ExtentReportManager.logStep("Upload " + staged.getName() + " (" + categoryOf(source.getName()).tab
                + " file) from the " + tabCategory.tab + " tab");
        UploadOutcome outcome = uploadFile(staged, uploadTimeout());
        boolean listedInTab = findCard(staged.getName()) != null;
        if (outcome.success()) {
            uploaded.put(staged.getName(), categoryOf(source.getName())); // stored: deleted in TC_09
        }
        ExtentReportManager.logInfo(tabCategory.tab + " tab, " + staged.getName() + ": dialog lists '." + ext + "'="
                + rules.lists(ext) + ", file input accepts it=" + rules.accepts(ext) + ", toast [" + outcome.toastType()
                + "] '" + outcome.message() + "', listed in " + tabCategory.tab + "=" + listedInTab);
        return new NegativeResult(tabCategory.tab, source.getName(), staged.getName(), categoryOf(source.getName()),
                rules.lists(ext), rules.accepts(ext), rules.lines(), outcome, listedInTab);
    }

    /** When true, a wrong-category file that the app stores fails the test (default false: reported as a warning). */
    public static boolean strictCategoryCheck() {
        return Boolean.parseBoolean(String.valueOf(ConfigReader.get("rcs.media.strict.category.check")).trim());
    }

    // ==================== Search ====================

    /** Searches the term in the tab and reads what is listed (the search text is left in place). */
    public SearchResult searchInTab(String tab, String term) {
        if (!tab.equals(getSelectedTabName()) || !isOnMediaLibrary()) {
            showTab(tab);
        }
        ExtentReportManager.logStep("Search '" + term + "' in " + tab);
        search(term);
        List<String> names = getCardNames();
        boolean empty = isEmptyMessageDisplayed();
        String message = getEmptyMessage();
        ExtentReportManager.logInfo(tab + " / '" + term + "': " + names + (empty ? " | message: " + message : ""));
        return new SearchResult(tab, term, names, empty, message);
    }

    /** Cards listed on page 1 of the tab with no search (count and names), for comparing after a search. */
    public List<String> listedWithoutSearch(String tab) {
        showTab(tab);
        return getCardNames();
    }

    public List<String> clearSearchAndList() {
        clearSearch();
        return getCardNames();
    }

    // ==================== Date range ====================

    /**
     * Uploads a new file, applies Last 7 Days on All Files and reads every listed card (all pages, at most
     * rcs.media.max.pages): cards dated outside the range shown, cards without a readable date, and whether the
     * new file is listed. Dates are compared in the browser's time zone (the zone the page renders them in).
     */
    public DateFilterResult filterLast7Days() throws IOException {
        UploadRules rules = readUploadRules(ALL_FILES);
        File source = resourceFiles(Category.IMAGES).get(0);
        UploadResult newUpload = uploadOne(ALL_FILES, "date", source, Category.IMAGES, rules);

        showTab(ALL_FILES);
        ExtentReportManager.logStep("Apply date range: Last 7 Days");
        selectDateRange("Last 7 Days");
        ZoneId zone = browserZone();
        LocalDate today = LocalDate.now(zone);
        LocalDate[] shown = getSelectedDateRange();
        LocalDate from = shown != null ? shown[0] : today.minusDays(6);
        LocalDate to = shown != null ? shown[1] : today;

        List<MediaCard> cards = getCardsOfAllPages(maxPages());
        List<String> outside = new ArrayList<>();
        List<String> undated = new ArrayList<>();
        for (MediaCard card : cards) {
            LocalDate date = card.uploadedDate();
            if (date == null) {
                undated.add(card.name() + " ('" + card.uploadedOn() + "')");
            } else if (date.isBefore(from) || date.isAfter(to)) {
                outside.add(card.name() + " = " + card.uploadedOn());
            }
        }
        boolean empty = isEmptyMessageDisplayed();

        boolean newListed = false;
        if (newUpload.uploadedName() != null) {
            search(newUpload.uploadedName());
            newListed = findCard(newUpload.uploadedName()) != null;
            clearSearch();
        }
        ExtentReportManager.logInfo("Range shown: " + getDateRangeText() + " | browser zone " + zone
                + " | today " + today + " | cards " + cards.size() + " | outside the range " + outside
                + " | without a date " + undated + " | new file listed " + newListed);
        return new DateFilterResult(zone.getId(), today, shown != null ? shown[0] : null,
                shown != null ? shown[1] : null, cards, outside, undated, empty, newUpload, newListed);
    }

    private ZoneId browserZone() {
        try {
            return ZoneId.of(getBrowserTimeZone());
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    // ==================== Delete ====================

    /**
     * Deletes every file this run uploaded, and only those: All Files is searched once for this run's name prefix
     * (unique per run, so no pre-existing file can match) and each listed file is deleted through its Settings menu.
     * Then one prefix search per tab (All Files, Documents, Images, Videos) confirms they are gone everywhere.
     */
    public List<DeleteResult> deleteUploadedFiles() {
        Map<String, DeleteOutcome> outcomes = new LinkedHashMap<>();
        uploaded.keySet().forEach(name -> outcomes.put(name, null)); // null = never listed for deletion
        showTab(ALL_FILES);
        search(prefix);
        int limit = uploaded.size() + 10; // bound for the loop, in case a delete does not remove the card
        for (int i = 0; i < limit; i++) {
            String name = firstListedOfRun();
            if (name == null) {
                search(prefix); // the list may have reloaded without the search, or the next page moved up
                name = firstListedOfRun();
                if (name == null) {
                    break;
                }
            }
            ExtentReportManager.logStep("Delete " + name);
            DeleteOutcome outcome = deleteFile(name);
            outcomes.put(name, outcome);
            ExtentReportManager.logInfo("Delete " + name + ": dialog shown=" + outcome.dialogShown() + " ('"
                    + outcome.dialogFileName() + "'), toast [" + outcome.toastType() + "] '" + outcome.message() + "'");
            if (!outcome.success()) {
                break; // stop rather than retry the same card
            }
        }

        // Verification: one prefix search per tab
        Map<String, List<String>> stillListed = new LinkedHashMap<>();
        for (String tab : EXPECTED_TABS) {
            stillListed.put(tab, searchInTab(tab, prefix).names());
        }
        showTab(ALL_FILES);

        List<DeleteResult> results = new ArrayList<>();
        for (Map.Entry<String, DeleteOutcome> entry : outcomes.entrySet()) {
            String name = entry.getKey();
            Category category = uploaded.getOrDefault(name, categoryOf(name));
            boolean goneAll = !stillListed.get(ALL_FILES).contains(name);
            boolean goneCategory = !stillListed.get(category.tab).contains(name);
            if (goneAll && goneCategory) {
                uploaded.remove(name);
            }
            results.add(new DeleteResult(name, category, entry.getValue(), goneAll, goneCategory));
        }
        return results;
    }

    // First card on the current page whose name carries this run's prefix, or null
    private String firstListedOfRun() {
        for (MediaCard card : getCards()) {
            if (card.name().startsWith(prefix)) {
                return card.name();
            }
        }
        return null;
    }

    /**
     * Clean-up for a run that stopped before TC_09: deletes what is still remembered, never throws. Returns the
     * names that could not be deleted.
     */
    public List<String> deleteRemainingQuietly() {
        if (uploaded.isEmpty()) {
            return List.of();
        }
        try {
            if (!isOnMediaLibrary()) {
                navigateToMediaLibrary();
            }
            openTab(ALL_FILES);
            for (String name : new ArrayList<>(uploaded.keySet())) {
                if (!name.startsWith(prefix)) {
                    continue;
                }
                try {
                    search(name);
                    if (findCard(name) == null || deleteFile(name).success()) {
                        uploaded.remove(name);
                    }
                } catch (Exception e) {
                    System.err.println("[MEDIA CLEAN-UP] Could not delete " + name + ": " + e.getMessage());
                }
            }
            clearSearch();
        } catch (Exception e) {
            System.err.println("[MEDIA CLEAN-UP] Media Library not reachable: " + e.getMessage());
        }
        if (!uploaded.isEmpty()) {
            System.err.println("[MEDIA CLEAN-UP] Left in the Media Library (delete them by hand): " + uploaded.keySet());
        }
        return new ArrayList<>(uploaded.keySet());
    }

    // ==================== Composite steps ====================

    /** Uploads made from one category tab: one file of its own category, then one file of each other category. */
    public record CategoryUploadResult(Category tab, UploadRules rules, List<UploadResult> uploads,
            List<NegativeResult> negatives) {
    }

    /**
     * TC_04 - TC_06: one file of the tab's category from the tab (every format was already uploaded in TC_03), then
     * a file of each other category from the same tab.
     */
    public CategoryUploadResult uploadInCategoryTab(Category tab) throws IOException {
        UploadRules rules = readUploadRules(tab.tab);
        List<UploadResult> uploads = uploadFirstResource(tab.tab, tab.route, tab);
        List<NegativeResult> negatives = new ArrayList<>();
        for (Category other : Category.values()) {
            if (other != tab) {
                negatives.add(uploadToWrongTab(tab, resourceFiles(other).get(0)));
            }
        }
        return new CategoryUploadResult(tab, rules, uploads, negatives);
    }

    /** Search of one category tab by this run's prefix (a partial name): its own files only, the one named included. */
    public record CategorySearch(Category category, String fileName, SearchResult byPrefix) {
    }

    /** Everything TC_07 searched. */
    public record SearchChecks(List<String> listBefore, String fullName, SearchResult exact, SearchResult partial,
            boolean partialCoversRun, SearchResult unknown, String searchTextAfterClear, List<String> listAfterClear,
            List<CategorySearch> categories, List<Category> categoriesWithoutFile) {
    }

    /**
     * TC_07: full name, partial name (this run's prefix) and an unknown name in All Files, clearing the search,
     * then a partial-name search in each category tab. Uses the names of files this run uploaded, never fixed values.
     */
    public SearchChecks runSearchChecks() {
        String prefix = getRunPrefix();
        List<String> before = listedWithoutSearch(ALL_FILES);
        String fullName = uploaded.keySet().iterator().next();
        SearchResult exact = searchInTab(ALL_FILES, fullName);
        SearchResult partial = searchInTab(ALL_FILES, prefix);
        // The list is paged: every file of this run is on page 1, or page 1 is full and there is a next page
        boolean covers = partial.names().size() == uploaded.size()
                || (partial.names().size() < uploaded.size() && hasNextPage());
        SearchResult unknown = searchInTab(ALL_FILES, prefix + "no_such_file");
        List<String> after = clearSearchAndList();
        String textAfter = getSearchValue();

        List<CategorySearch> categories = new ArrayList<>();
        List<Category> without = new ArrayList<>();
        for (Category category : Category.values()) {
            List<String> own = uploadedNames(category);
            if (own.isEmpty()) {
                without.add(category);
                ExtentReportManager.logWarning("No " + category.tab + " file of this run to search for");
                continue;
            }
            // Switching tab drops the search text, so no separate clear is needed between tabs
            categories.add(new CategorySearch(category, own.get(0), searchInTab(category.tab, prefix)));
        }
        showTab(ALL_FILES);
        return new SearchChecks(before, fullName, exact, partial, covers, unknown, textAfter, after, categories, without);
    }

    // ==================== Checks (lists of problems; empty = as expected) ====================

    /** Problems of one category tab check (TC_02). */
    public List<String> tabProblems(TabCheck check) {
        List<String> problems = new ArrayList<>();
        String tab = check.tab();
        if (!check.before().visible()) {
            problems.add(tab + ": tab not visible");
        }
        if (!check.before().enabled()) {
            problems.add(tab + ": tab not enabled");
        }
        if (!check.after().selected() || !tab.equals(getSelectedTabName())) {
            problems.add(tab + ": tab not selected after the click");
        }
        if (!check.after().highlighted()) {
            problems.add(tab + ": tab not highlighted after the click");
        }
        Category category = Category.ofTab(tab);
        String route = category == null ? "/media/all" : "/media/" + category.route;
        if (!check.url().endsWith(route)) {
            problems.add(tab + ": URL " + check.url() + " does not end with " + route);
        }
        if (!check.listingShown()) {
            problems.add(tab + ": no cards and no empty message");
        }
        if (!check.wrongKind().isEmpty()) {
            problems.add(tab + ": cards of another category listed: " + check.wrongKind());
        }
        return problems;
    }

    /**
     * Problems of uploads (TC_03 - TC_06): confirm step naming the file, success toast, listed with its name,
     * extension and type, file size shown, and a Media Preview that matches (image shown for images).
     */
    public static List<String> uploadProblems(List<UploadResult> results, String tab) {
        List<String> problems = new ArrayList<>();
        if (results.isEmpty()) {
            problems.add("No resource files configured to upload");
        }
        int listed = 0;
        for (UploadResult r : results) {
            if (r.skipReason() != null) {
                problems.add(r.source() + " was not uploaded: " + r.skipReason());
                continue;
            }
            String name = r.uploadedName();
            UploadOutcome o = r.outcome();
            if (!o.confirmShown() || !name.equals(o.confirmFileName())) {
                problems.add(name + ": Confirm File Upload not shown for this file ('" + o.confirmFileName() + "')");
            }
            if (!r.uploaded() || !o.message().contains("File uploaded successfully")) {
                problems.add(name + ": no success toast - [" + o.toastType() + "] '" + o.message() + "'");
            }
            MediaCard card = r.listed();
            if (card == null) {
                problems.add(name + " is not listed in " + tab + " after the upload");
                continue;
            }
            listed++;
            if (!card.kind().equals(r.category().kind)) {
                problems.add(name + ": card shows a " + card.kind() + ", expected " + r.category().kind);
            }
            if (!extension(card.name()).equals(extension(r.source()))) {
                problems.add(name + ": listed as " + card.name());
            }
            if (card.fileSize().isEmpty()) {
                problems.add(name + ": no file size on the card");
            }
            if (!name.equals(r.preview().get("Full Name"))) {
                problems.add(name + ": Full Name in the preview is '" + r.preview().get("Full Name") + "'");
            }
            String type = r.preview().getOrDefault("File Type", "");
            String mime = r.preview().getOrDefault("Mime Type", "");
            switch (r.category()) {
                case IMAGES -> {
                    if (!"image".equals(type) || !mime.startsWith("image/")) {
                        problems.add(name + ": preview File Type '" + type + "', Mime Type '" + mime + "'");
                    }
                    if (!card.thumbnailLoaded()) {
                        problems.add(name + ": card thumbnail not shown");
                    }
                    if (!r.previewImageShown()) {
                        problems.add(name + ": image not shown in the preview");
                    }
                }
                case VIDEOS -> {
                    if (!"video".equals(type) || !mime.startsWith("video/")) {
                        problems.add(name + ": preview File Type '" + type + "', Mime Type '" + mime + "'");
                    }
                }
                case DOCUMENTS -> {
                    if (mime.startsWith("image/") || mime.startsWith("video/")) {
                        problems.add(name + ": document stored as " + mime);
                    }
                }
            }
        }
        ExtentReportManager.logInfo(listed + " of " + results.size() + " file(s) uploaded and listed in " + tab);
        return problems;
    }

    /**
     * Problems of files of other categories uploaded from a category tab: the tab's dialog and file input must not
     * offer them, and they must never be listed in the tab. When the app refuses them, a message must be shown.
     * When the app stores them anyway (it files them under their own category), that is reported as a warning, or
     * as a problem with rcs.media.strict.category.check=true.
     */
    public List<String> negativeProblems(List<NegativeResult> negatives) {
        List<String> problems = new ArrayList<>();
        for (NegativeResult neg : negatives) {
            String file = neg.uploadedName() + " (" + neg.fileCategory().tab + " file)";
            if (neg.listedByTab()) {
                problems.add(neg.tab() + " dialog lists the format of " + file + ": " + neg.tabFormatLines());
            }
            if (neg.acceptedByPicker()) {
                problems.add(neg.tab() + " file input accepts " + file);
            }
            if (neg.listedInTab()) {
                problems.add(file + " is listed in the " + neg.tab() + " tab");
            }
            if (neg.rejected()) {
                if (neg.outcome() == null || neg.outcome().message().isEmpty()) {
                    problems.add(file + ": refused on " + neg.tab() + " without a message");
                } else {
                    ExtentReportManager.logPass(file + " refused on " + neg.tab() + ": '" + neg.outcome().message() + "'");
                }
            } else {
                String finding = file + " uploaded from the " + neg.tab() + " tab was accepted by the app ('"
                        + neg.outcome().message() + "') and stored under " + neg.fileCategory().tab
                        + " - only the file picker's filter restricts the type. Deleted in TC_09.";
                if (strictCategoryCheck()) {
                    problems.add(finding);
                } else {
                    ExtentReportManager.logWarning(finding);
                }
            }
        }
        return problems;
    }

    /** Problems of the unsupported-type upload: it must be refused with "Invalid file type" and not listed. */
    public static List<String> unsupportedProblems(UploadResult r) {
        List<String> problems = new ArrayList<>();
        if (r.uploaded()) {
            problems.add("Unsupported file was uploaded: " + r.outcome());
        }
        if (r.listed() != null) {
            problems.add("Unsupported file is listed: " + r.listed());
        }
        if (!r.outcome().message().toLowerCase(Locale.ROOT).contains("invalid file type")) {
            problems.add("Validation message for the unsupported file: '" + r.outcome().message() + "'");
        }
        return problems;
    }

    /** Problems of the per-category searches of TC_07. */
    public static List<String> categorySearchProblems(List<CategorySearch> searches) {
        List<String> problems = new ArrayList<>();
        for (CategorySearch s : searches) {
            if (!s.byPrefix().names().contains(s.fileName())) {
                problems.add(s.category().tab + ": search does not list " + s.fileName());
            }
            for (String name : s.byPrefix().names()) {
                if (categoryOf(name) != s.category()) {
                    problems.add(s.category().tab + ": partial search lists " + name);
                }
            }
        }
        return problems;
    }

    /** Problems of TC_09: confirmation naming the file, success toast, gone from All Files and its category tab. */
    public static List<String> deleteProblems(List<DeleteResult> results) {
        List<String> problems = new ArrayList<>();
        for (DeleteResult r : results) {
            DeleteOutcome o = r.outcome();
            if (o == null) {
                problems.add(r.name() + " was not listed for deletion");
                continue;
            }
            if (!o.dialogShown() || !r.name().equals(o.dialogFileName())) {
                problems.add(r.name() + ": delete confirmation not shown for this file ('" + o.dialogFileName() + "')");
            }
            if (!o.success() || !o.message().toLowerCase(Locale.ROOT).contains("deleted successfully")) {
                problems.add(r.name() + ": no success toast - [" + o.toastType() + "] '" + o.message() + "'");
            }
            if (!r.goneFromAllFiles()) {
                problems.add(r.name() + " still listed in All Files");
            }
            if (!r.goneFromCategory()) {
                problems.add(r.name() + " still listed in " + r.category().tab);
            }
        }
        return problems;
    }

    // ==================== Settings ====================

    private static Duration uploadTimeout() {
        return Duration.ofSeconds(intSetting("rcs.media.upload.timeout.seconds", 90));
    }

    private static int maxPages() {
        return intSetting("rcs.media.max.pages", 10);
    }

    private static int intSetting(String key, int fallback) {
        try {
            String value = ConfigReader.get(key);
            return value == null || value.isBlank() ? fallback : Math.max(1, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static List<String> names(List<MediaCard> cards) {
        List<String> names = new ArrayList<>();
        cards.forEach(c -> names.add(c.name()));
        return names;
    }
    // ==================== Utilities ====================

    // A dialog fading out is removed from the DOM between the find and the check: that counts as not displayed
    private boolean isDisplayed(By locator) {
        for (WebElement element : driver.findElements(locator)) {
            try {
                if (element.isDisplayed()) {
                    return true;
                }
            } catch (StaleElementReferenceException e) {
                // removed meanwhile
            }
        }
        return false;
    }

    private String textContent(WebElement element) {
        return str(js().executeScript("return arguments[0].textContent;", element)).replaceAll("\\s+", " ").trim();
    }

    private static String str(Object value) {
        return value == null ? "" : value.toString();
    }

    private void jsScrollIntoView(WebElement element) {
        js().executeScript("arguments[0].scrollIntoView({block: 'center'});", element);
    }

    private void jsClick(WebElement element) {
        js().executeScript("arguments[0].click();", element);
    }

    private JavascriptExecutor js() {
        return (JavascriptExecutor) driver;
    }

    // rcs.media.poll.millis: interval of the list / thumbnail polling (default 400 ms)
    private static long configuredPollMillis() {
        try {
            String value = ConfigReader.get("rcs.media.poll.millis");
            return value == null || value.isEmpty() ? 400L : Math.max(100L, Long.parseLong(value));
        } catch (NumberFormatException e) {
            return 400L;
        }
    }

    // Short settle pause before the list polling starts (the reload begins asynchronously after an action)
    private void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
