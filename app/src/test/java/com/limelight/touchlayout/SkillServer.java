package com.limelight.touchlayout;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.core.app.ApplicationProvider;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

/** Gives the app a few skills from a server on this computer. The format is the real one, the pictures are not. */
public final class SkillServer implements Closeable {
    /** English, traditional Chinese, the name in mainland China, tags, colour of the icon. */
    private static final Object[][] SKILLS = {
            {"Boneshatter", "碎骨", "七伤破", "attack\",\"melee\",\"strike", Color.RED},
            {"Sunder", "大地震擊", "裂地击", "attack\",\"melee\",\"slam", Color.YELLOW},
            {"Leap Slam", "躍擊", "跃击", "attack\",\"slam\",\"travel", Color.CYAN},
            {"Intimidate", "威嚇", "威吓", "warcry\",\"area", Color.MAGENTA},
            {"Hammer of the Gods", "眾神之錘", "诸神之锤", "attack\",\"slam", Color.GREEN},
            {"Ice Shards", "寒冰碎片", "冰片弹", "projectile", Color.BLUE},
            {"Ice Fragments", "寒冰碎片", "寒冰碎块", "projectile", Color.WHITE},
    };

    final MiniServer server = new MiniServer();

    public SkillServer(File folder) throws IOException {
        StringBuilder english = new StringBuilder(), chinese = new StringBuilder();
        StringBuilder names = new StringBuilder("{\"patch\":\"1\",\"build_names\":{\"a\":[1,{}]},\"entity_aliases\":[[\"base_item\",\"Boneshatter\",\"zh-CN\",\"X\"]");
        for (Object[] skill : SKILLS) {
            String key = "\"" + skill[0] + "\":{\"base_item\":{\"display_name\":\"";
            String file = "Art/" + ((String) skill[0]).replace(" ", "");
            english.append(english.length() == 0 ? "{" : ",").append(key).append(skill[0]).append("\"},\"gem_type\":\"active\",\"crafting_types\":[\"Mace\"],")
                    .append("\"tags\":[\"grants_active_skill\",\"").append(skill[3]).append("\"],\"icon_dds_file\":\"").append(file).append(".dds\"}");
            chinese.append(chinese.length() == 0 ? "{" : ",").append(key).append(skill[1]).append("\"}}");
            names.append(",[\"skill\",\"").append(skill[0]).append("\",\"zh-CN\",\"").append(skill[2]).append("\"]");
            Bitmap bitmap = Bitmap.createBitmap(88, 88, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor((int) skill[4]);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertTrue(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out));
            server.files.put(file + ".webp", out.toByteArray());
        }
        server.files.put("skill_gems.json", english.append("}").toString().getBytes(StandardCharsets.UTF_8));
        server.files.put("Traditional Chinese/skill_gems.json", chinese.append("}").toString().getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(compressed)) {
            out.write(names.append("],\"other\":[]}").toString().getBytes(StandardCharsets.UTF_8));
        }
        server.files.put("zh_localization.json.gz", compressed.toByteArray());
        server.files.put("zh_community_aliases.json", ("{\"大锤\":{\"entities\":[[\"gem\",\"Hammer of the Gods\"],[\"gem\",\"Unknown\"]],\"note\":\"\"},"
                + "\"冰\":{\"entities\":[[\"gem\",\"Ice Shards\"],[\"gem\",\"Ice Fragments\"]]}}").getBytes(StandardCharsets.UTF_8));

        Context context = ApplicationProvider.getApplicationContext();
        try {
            Field instance = SkillCatalog.class.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, new SkillCatalog(new File(folder, "skills"), SkillCatalog.readTable(context),
                    new String[]{server.url()}, server.url(), server.url()));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
