package com.zacmods.minefield.block;

import com.zacmods.minefield.game.Board;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One square of the board. Its look comes from the TILE property (see Board for the values).
 * A flagged tile has a fence-height collision box, so nobody can stroll onto a flag by accident.
 */
public class TileBlock extends Block {
	public static final IntegerProperty TILE = IntegerProperty.create("tile", 0, Board.MAX_VALUE);
	private static final VoxelShape FLAG_POST = Shapes.box(0.0, 0.0, 0.0, 1.0, 1.5, 1.0);

	public TileBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(TILE, Board.COVERED));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(TILE);
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(TILE) == Board.FLAGGED ? FLAG_POST : Shapes.block();
	}
}
