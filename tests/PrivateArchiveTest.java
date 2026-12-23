package cn.lin.wificalling;

import java.util.Collections;
import java.util.List;

public final class PrivateArchiveTest {
    public static void main(String[] args) throws Exception {
        SceneRule night = new SceneRule("Evening", "wifi", "HomePrivateNetwork", false, 1200, 0,
            "Proxy","Fast","Selected");
        PrivateArchive codec = PrivateArchive.INSTANCE;
        String text = codec.seal(Collections.emptyList(), Collections.singletonList(night), "测试 archive!".toCharArray());
        if (text.contains("HomePrivateNetwork") || text.contains("Evening")) throw new AssertionError("Plaintext metadata");
        List<SceneRule> scenes = codec.open(text, "测试 archive!".toCharArray()).getScenes();
        if (scenes.size() != 1 || !night.equals(scenes.get(0))) throw new AssertionError("Encrypted scene round trip");
        try {
            codec.open(text, "other test password".toCharArray());
            throw new AssertionError("Unexpected success");
        } catch (IllegalStateException expected) {}
        System.out.println("Private archive: Unicode password, encrypted labels, round trip and incorrect password passed");
    }
}
