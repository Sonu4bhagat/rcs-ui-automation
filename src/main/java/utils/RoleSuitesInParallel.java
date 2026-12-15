package utils;

import org.testng.IAlterSuiteListener;
import org.testng.xml.XmlClass;
import org.testng.xml.XmlSuite;
import org.testng.xml.XmlTest;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets the role suites of a multi-suite run (e.g. the Jenkins-generated selected-suites.xml) run at the same
 * time without logging each other out.
 *
 * Logging out ends every session of that user, in every browser. So suites of different roles (separate
 * accounts) may overlap, but the Common suite - which logs in and out as every role - must not overlap
 * any of them. TestNG runs child suites before their parent, so this nests the role suites under the Common
 * suite: the role suites run together (up to the Surefire "suitethreadpoolsize"), then Common runs alone.
 *
 * The RCS suite (tests.rcs) logs in with the same Enterprise account as the Enterprise suite, so it must not
 * overlap that suite either: it runs after the role suites and before Common (roles -> RCS -> Common).
 * Without an RCS suite the order is unchanged.
 *
 * Register it in the parent suite file's &lt;listeners&gt;; a suite without child suites is left unchanged.
 */
public class RoleSuitesInParallel implements IAlterSuiteListener {

    private static final String COMMON_PACKAGE = "tests.common.";
    private static final String RCS_PACKAGE = "tests.rcs.";

    @Override
    public void alter(List<XmlSuite> suites) {
        for (XmlSuite parent : suites) {
            List<XmlSuite> common = new ArrayList<>();
            List<XmlSuite> rcs = new ArrayList<>();
            List<XmlSuite> roles = new ArrayList<>();
            for (XmlSuite child : parent.getChildSuites()) {
                if (isSuiteOf(child, COMMON_PACKAGE)) {
                    common.add(child);
                } else if (isSuiteOf(child, RCS_PACKAGE)) {
                    rcs.add(child);
                } else {
                    roles.add(child);
                }
            }

            // Stages in run order; a stage starts only after the previous stage has finished
            List<List<XmlSuite>> stages = new ArrayList<>();
            for (List<XmlSuite> stage : List.of(roles, rcs, common)) {
                if (!stage.isEmpty()) {
                    stages.add(stage);
                }
            }
            if (stages.size() < 2) {
                continue; // nothing that must be kept apart - TestNG already runs sibling suites in parallel
            }

            for (int i = 1; i < stages.size(); i++) {
                XmlSuite runsAfter = stages.get(i).get(0);
                for (XmlSuite earlier : stages.get(i - 1)) {
                    earlier.setParentSuite(runsAfter);
                    runsAfter.getChildSuites().add(earlier);
                }
            }
            List<XmlSuite> last = stages.get(stages.size() - 1);
            parent.getChildSuites().clear();
            parent.getChildSuites().addAll(last);

            List<String> order = new ArrayList<>();
            for (List<XmlSuite> stage : stages) {
                order.add(names(stage));
            }
            System.out.println("[RoleSuitesInParallel] Running " + String.join(", then ", order)
                    + " (suites within a step run in parallel)");
        }
    }

    /** A suite whose classes are all in the given package (e.g. tests.common = shared across roles). */
    private static boolean isSuiteOf(XmlSuite suite, String packagePrefix) {
        boolean any = false;
        for (XmlTest test : suite.getTests()) {
            for (XmlClass cls : test.getXmlClasses()) {
                if (!cls.getName().startsWith(packagePrefix)) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    private static String names(List<XmlSuite> suites) {
        List<String> names = new ArrayList<>();
        for (XmlSuite suite : suites) {
            names.add(suite.getName());
        }
        return String.join(", ", names);
    }
}
