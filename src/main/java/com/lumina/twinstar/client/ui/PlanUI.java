package com.lumina.twinstar.client.ui;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import com.lumina.corelib.util.BigAmountFormat;
import com.lumina.twinstar.Twinstar;
import com.lumina.twinstar.order.PlanView;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What the plan screen, the order screen and the crafting graphs share: colours, and the words and numbers they write. */
public final class PlanUI {
    /** the look of both twin-star screens */
    static final ResourceLocation STYLESHEET = ResourceLocation.fromNamespaceAndPath(Twinstar.MODID, "lss/twinstar.lss");

    public static final int TEXT = 0xFFDEDEEA;
    public static final int DIM = 0xFF8C8CA2;
    public static final int CRAFT = 0xFF96ACFF;
    public static final int GOOD = 0xFF78E296;
    public static final int BAD = 0xFFFF7474;
    public static final int AVOID_COLOR = 0xFFF0B060;
    public static final int KEEP_COLOR = 0xFF5AB4FF;
    public static final int LOOP_COLOR = 0xFFC890FF;

    private PlanUI() {
    }

    public static MutableComponent coloured(MutableComponent text, int argb) {
        return text.withColor(argb & 0xFFFFFF);
    }

    public static List<Component> rowTooltip(PlanView.Row row) {
        List<Component> lines = new ArrayList<>();
        lines.add(AEKeyRendering.getDisplayName(row.key()));
        lines.add(Component.translatable("gui.twinstar.plan.uses", fullText(row.amount(), row.key())));
        if (!row.runs().isEmpty())
            lines.add(Component.translatable("gui.twinstar.plan.runs", fullText(row.runs(), null)).withColor(CRAFT));
        if (!row.stock().isEmpty())
            lines.add(Component.translatable("gui.twinstar.plan.stock", fullText(row.stock(), row.key())));
        if (row.infinite())
            lines.add(Component.translatable("gui.twinstar.plan.infinite").withColor(GOOD));
        if (!row.missing().isEmpty())
            lines.add(Component.translatable("gui.twinstar.plan.missing", fullText(row.missing(), row.key())).withColor(BAD));
        if (row.missingMachine() != null)
            lines.add(Component.translatable("gui.twinstar.plan.missing_machine", AEKeyRendering.getDisplayName(row.missingMachine()))
                    .withColor(BAD));
        if (row.shared())
            lines.add(Component.translatable("gui.twinstar.plan.shared.tooltip").withColor(DIM));
        return lines;
    }

    // ── amounts (sent as digits when they fit a long, else already in unit form) ──

    private static @Nullable BigInteger digits(String s) {
        if (s.isEmpty() || s.length() > 19)
            return null;
        for (int i = 0; i < s.length(); i++)
            if (!Character.isDigit(s.charAt(i)))
                return null;
        return new BigInteger(s);
    }

    public static String shortText(String s, @Nullable AEKey key) {
        BigInteger v = digits(s);
        if (v == null)
            return s;
        if (key != null && key.getAmountPerUnit() > 1)
            return BigAmountFormat.shortForm(v, key.getAmountPerUnit(), unit(key));
        return BigAmountFormat.unitForm(v);
    }

    public static String fullText(String s, @Nullable AEKey key) {
        BigInteger v = digits(s);
        if (v == null)
            return s;
        if (key != null && key.getAmountPerUnit() > 1)
            return BigAmountFormat.fullForm(v, key.getAmountPerUnit(), unit(key));
        return NumberFormat.getInstance().format(v);
    }

    private static String unit(AEKey key) {
        String u = key.getUnitSymbol();
        return u != null ? u : "";
    }

    public static String limit(String s) {
        return s.isEmpty() ? "∞" : shortText(s, null);
    }

    public static Component errorText(String code) {
        return Component.translatableWithFallback("gui.twinstar.plan.error." + code.toLowerCase(Locale.ROOT), code);
    }

    /** An amount (base units, decimal text) as a field shows it. */
    public static String fieldText(String baseUnits, int perUnit) {
        return OrderUI.fieldText(baseUnits, perUnit);
    }
}
