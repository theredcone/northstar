package com.northstar.zerog.init;

import com.northstar.zerog.Northstar;
import com.northstar.zerog.block.HandleBlock;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public class NorthstarBlocks {
    public static final Block HANDLE = registerBlock("handle",
            new HandleBlock(AbstractBlock.Settings.create().nonOpaque().strength(30)));

    private static Block registerBlock(String name, Block block) {
        registerBlockItem(name, block);
        return Registry.register(Registries.BLOCK, Northstar.id(name), block);
    }

    private static void registerBlockItem(String name, Block block) {
        Registry.register(Registries.ITEM, Northstar.id(name), new BlockItem(block, new Item.Settings()));
    }

    public static void init() {}
}
