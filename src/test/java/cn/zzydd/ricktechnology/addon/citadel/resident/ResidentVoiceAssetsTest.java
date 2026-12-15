package cn.zzydd.ricktechnology.addon.citadel.resident;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class ResidentVoiceAssetsTest {
    private static final String ASSETS = "/assets/rick_technology_addon/";

    public static void main(String[] args) throws IOException {
        try (var reader = new InputStreamReader(resource("sounds.json"), StandardCharsets.UTF_8)) {
            var definitions = JsonParser.parseReader(reader).getAsJsonObject();
            assert ResidentVoiceCue.values().length == 13;
            Set<String> paths = new HashSet<>();
            for (ResidentVoiceCue cue : ResidentVoiceCue.values()) {
                for (int i = 0; i < cue.variants(); i++) {
                    var clips = definitions.getAsJsonObject(cue.soundKey(i)).getAsJsonArray("sounds");
                    assert clips.size() == 1 : cue.soundKey(i);
                    var clip = clips.get(0).getAsJsonObject();
                    String path = clip.get("name").getAsString();
                    assert path.equals("rick_technology_addon:voice_silence");
                    assert paths.add(cue.soundKey(i)) : path;
                    assert clip.get("attenuation_distance").getAsInt() == ResidentVoiceCue.RANGE;
                    try (var stream = resource("sounds/" + path.split(":", 2)[1] + ".ogg")) {
                        byte[] header = stream.readNBytes(44);
                        assert header.length == 44 && header[39] == 1
                            && new String(header, 0, 4, StandardCharsets.US_ASCII).equals("OggS")
                            && new String(header, 29, 6, StandardCharsets.US_ASCII).equals("vorbis") : path;
                    }
                }
            }
            assert paths.size() == 86;
            assert definitions.keySet().stream().filter(key -> key.startsWith("citadel.rick.")).count() == paths.size();
            System.out.println("PASS public resident events: 86 silent variants");
        }
    }

    private static InputStream resource(String path) {
        return Objects.requireNonNull(ResidentVoiceAssetsTest.class.getResourceAsStream(ASSETS + path), path);
    }
}
