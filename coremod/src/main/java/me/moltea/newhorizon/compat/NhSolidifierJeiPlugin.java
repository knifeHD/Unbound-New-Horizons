package me.moltea.newhorizon.compat;

import me.moltea.newhorizon.block.NhFluidSolidifierBlockEntity;
import me.moltea.newhorizon.block.NhFluidSolidifierBlockEntity.Kind;
import me.moltea.newhorizon.block.NhFluidSolidifierBlockEntity.Solidify;
import me.moltea.newhorizon.registry.NhFluidSolidifierRegistry;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.client.recipe_viewer.jei.MekanismJEI;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.neoforge.NeoForgeTypes;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 基础流体固化机 JEI 配方页（COREMOD 自包含，零 {@code me.moltea.unbound.*} 依赖）。
 *
 * <p>unbound 仍在时由 unbound 的 {@code SolidifierJei} 显示（配方与 coremod 11 条逐字一致），
 * 避免重复 JEI 类别；unbound 移除后本插件自动接管，保证 JEI 仍可查「模具 + 流体/化学品 → 产物」。
 */
@JeiPlugin
public final class NhSolidifierJeiPlugin implements IModPlugin {

    private static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath("new_horizoncore", "fluid_solidifier_jei");
    private static final ResourceLocation BG =
            ResourceLocation.fromNamespaceAndPath("new_horizoncore", "textures/gui/nh_jei_bg.png");
    private static final ResourceLocation ARROW =
            ResourceLocation.fromNamespaceAndPath("new_horizoncore", "textures/gui/nh_jei_arrow.png");
    public static final RecipeType<Solidify> TYPE =
            RecipeType.create("new_horizoncore", "fluid_solidifier", Solidify.class);

    private static boolean active() {
        return !ModList.get().isLoaded("unbound");
    }

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        if (active()) {
            registration.addRecipeCategories(new Category(registration.getJeiHelpers().getGuiHelper()));
        }
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        if (active()) {
            registration.addRecipes(TYPE, NhFluidSolidifierBlockEntity.RECIPES);
        }
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        if (active()) {
            registration.addRecipeCatalyst(
                    new ItemStack(NhFluidSolidifierRegistry.SOLIDIFIER_ITEM.get()), TYPE);
        }
    }

    private static final class Category implements IRecipeCategory<Solidify> {
        private final IDrawable background;
        private final IDrawable icon;
        private final IDrawable arrow;

        private Category(IGuiHelper helper) {
            this.background = helper.drawableBuilder(BG, 0, 0, 90, 46).setTextureSize(90, 46).build();
            this.icon = helper.createDrawableItemStack(
                    new ItemStack(NhFluidSolidifierRegistry.SOLIDIFIER_ITEM.get()));
            this.arrow = helper.drawableBuilder(ARROW, 0, 0, 20, 20).setTextureSize(20, 20).build();
        }

        @Override public RecipeType<Solidify> getRecipeType() { return TYPE; }
        @Override public Component getTitle() { return Component.translatable("jei.new_horizoncore.fluid_solidifier"); }
        @Override public IDrawable getBackground() { return background; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public int getWidth() { return 90; }
        @Override public int getHeight() { return 46; }
        @Override public boolean needsRecipeBorder() { return false; }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, Solidify r, IFocusGroup focuses) {
            if (!r.mold().isEmpty()) {
                builder.addSlot(RecipeIngredientRole.INPUT, 1, 1).addItemStack(item(r.mold(), 1));
            }
            IRecipeSlotBuilder input = builder.addSlot(RecipeIngredientRole.INPUT, 23, 1);
            if (r.kind() == Kind.CHEMICAL) {
                ChemicalStack chem = chemical(r.id(), r.amount());
                if (!chem.isEmpty()) {
                    input.addIngredient(MekanismJEI.TYPE_CHEMICAL, chem);
                }
            } else {
                Fluid f = BuiltInRegistries.FLUID.get(ResourceLocation.parse(r.id()));
                if (f != null) {
                    input.addIngredient(NeoForgeTypes.FLUID_STACK, new FluidStack(f, r.amount()));
                }
            }
            builder.addSlot(RecipeIngredientRole.OUTPUT, 69, 1).addItemStack(item(r.output(), r.count()));
        }

        @Override
        public void draw(Solidify r, IRecipeSlotsView slots, GuiGraphics g, double mx, double my) {
            arrow.draw(g, 45, 2);
            Font font = Minecraft.getInstance().font;
            g.drawString(font, r.amount() + " mB", 2, 25, -12566464, false);
            g.drawString(font, String.format("%.1fs   %d FE/t", r.ticks() / 20.0F, r.energy()),
                    2, 35, -12566464, false);
        }

        private static ItemStack item(String id, int count) {
            Item it = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            return new ItemStack(it, count);
        }

        private static ChemicalStack chemical(String id, int amount) {
            Chemical c = MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.parse(id));
            if (c == null) {
                return ChemicalStack.EMPTY;
            }
            ChemicalStack s = new ChemicalStack(c, amount);
            return s.isEmpty() ? ChemicalStack.EMPTY : s;
        }
    }
}
