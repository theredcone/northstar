package com.northstar.zerog.init;

import com.northstar.zerog.Northstar;
import com.northstar.zerog.block.HandleBlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public class NorthstarBlockEntities {
    public static final BlockEntityType<HandleBlockEntity> HANDLE_ENTITY =
            Registry.register(Registries.BLOCK_ENTITY_TYPE, Northstar.id("handle"),
                    BlockEntityType.Builder.create(HandleBlockEntity::new, NorthstarBlocks.HANDLE).build(null));

    public static void init() {}
}
