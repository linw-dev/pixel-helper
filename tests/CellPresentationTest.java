package cn.lin.wificalling;

public final class CellPresentationTest {
    public static void main(String[] args) {
        // NSA/CA secondary cells may not have isRegistered set; they are not neighbors.
        equal(1, CellPresentation.role("secondary", false));
        equal("辅服务小区", CellPresentation.roleLabel("secondary", false));
        equal(0, CellPresentation.role("primary", true));
        equal(2, CellPresentation.role("unknown", true));
        equal(3, CellPresentation.role("none", false));
        equal(4, CellPresentation.role("unknown", false));
        equal("未上报", CellPresentation.metric(null, "dBm"));
        equal("未上报", CellPresentation.metric(Integer.MAX_VALUE, "dB"));
        equal("0 dB", CellPresentation.metric(0, "dB"));
        equal("-103 dBm", CellPresentation.metric(-103, "dBm"));
        equal("13 dB", CellPresentation.metric(13, "dB"));
        equal("未上报", CellPresentation.age(-1));
        equal("不足 1 秒", CellPresentation.age(500));
        equal("17 秒前", CellPresentation.age(17000));
        System.out.println("CellPresentation: cell roles, missing values, units and measurement age passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
