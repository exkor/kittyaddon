package com.exkor.kittyaddon.kitty;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/**
 * The cat's pixel art: a front-facing sitting pose and a side-on walk cycle, painted with a coat pattern, an
 * accessory on its head, and an expression. Everything goes into one grid first so the outline wraps the cat and
 * its hat together, and so the walk can be mirrored to face left.
 */
public final class KittySprite {
	/**
	 * Sitting, 16x15. B body, D side shade, C chest tuft, P inner ear / nose, E eye, W eye shine, F paws.
	 */
	private static final String[] SIT = {
			"...B......B.....",
			"..BPB....BPB....",
			"..BPPBBBBPPB....",
			"..BBBBBBBBBB....",
			".BBEEBBBBEEBB...",
			".BBEWBBBBEWBB...",
			".BBBBBPPBBBBB...",
			"..BBBBBBBBBB....",
			"...BBBBBBBB.....",
			"..BBBBCCBBBB....",
			".DBBBBCCBBBBD...",
			".DBBBBBBBBBBD...",
			".DBBBBBBBBBBD...",
			".DBBBBBBBBBBD...",
			".BBFFBBBBFFBB...",
	};
	/** Walking, side-on facing right, 18x12 plus 4 spare columns for hats; legs are added per frame. */
	private static final String[] WALK = {
			"............B..B......",
			"...........BPBBPB.....",
			"...........BBBBBB.....",
			"...........BBBBEBB....",
			"...........BBBBBBP....",
			"..........BBBBBBB.....",
			"..DBBBBBBBBBBBBB......",
			"...BBBBBBBBBBBBB......",
			"...DBBBBBBBBBBBC......",
			"......................",
			"......................",
			"......................",
	};
	private static final int[][] TAIL_DOWN = {{13, 13}, {13, 14}, {12, 15}, {11, 15}, {10, 15}, {9, 14}};
	private static final int[][] TAIL_UP = {{13, 13}, {12, 14}, {11, 14}, {10, 15}, {9, 15}, {8, 14}};
	private static final int[][] WALK_TAIL_DOWN = {{6, 1}, {5, 1}, {4, 0}, {3, 0}};
	private static final int[][] WALK_TAIL_UP = {{6, 1}, {5, 1}, {4, 1}, {3, 1}, {2, 2}};
	/** Leg columns per walk frame (2 wide each), rows 9-10 are leg, row 11 is paw. */
	private static final int[][] LEGS_A = {{3, 4}, {6, 7}, {11, 12}, {14, 15}};
	private static final int[][] LEGS_B = {{4, 5}, {7, 8}, {10, 11}, {13, 14}};
	/** Rows above the cat for hats. */
	private static final int HEADROOM = 7;

	public enum Pose {
		SIT(16, 15), WALK_A(22, 12), WALK_B(22, 12), BAT(16, 15), SCARED(16, 15);

		public final int width;
		public final int height;

		Pose(int width, int height) {
			this.width = width;
			this.height = height;
		}

		boolean walking() {
			return this == WALK_A || this == WALK_B;
		}
	}

	public enum Corner { BOTTOM_RIGHT, BOTTOM_LEFT }

	public enum Eyes { OPEN, CLOSED, HAPPY, STARS, WIDE, LOOK_LEFT, LOOK_RIGHT, SAD }

	/** How the cat looks right now. */
	public record Look(Coat coat, Accessory accessory, Eyes eyes, boolean mouthOpen, boolean tailUp, boolean tear,
			boolean facingLeft) {
		public static Look of(Coat coat, Accessory accessory, Eyes eyes) {
			return new Look(coat, accessory, eyes, false, false, false, false);
		}
	}

	private KittySprite() {
	}

	/**
	 * Draws the cat with its top-left at the current origin, {@code scale} screen pixels per art pixel. Hats stick
	 * up above the origin.
	 */
	public static void draw(GuiGraphicsExtractor graphics, Pose pose, Look look, int scale, long now) {
		int width = pose.width;
		int rows = pose.height + HEADROOM;
		char[][] grid = new char[rows][width];
		for (char[] row : grid) {
			java.util.Arrays.fill(row, '.');
		}
		String[] art = pose.walking() ? WALK : SIT;
		for (int r = 0; r < art.length; r++) {
			for (int c = 0; c < width; c++) {
				grid[r + HEADROOM][c] = art[r].charAt(c);
			}
		}
		if (pose.walking()) {
			for (int[] leg : pose == Pose.WALK_A ? LEGS_A : LEGS_B) {
				for (int c : leg) {
					grid[HEADROOM + 9][c] = 'B';
					grid[HEADROOM + 10][c] = 'B';
					grid[HEADROOM + 11][c] = 'F';
				}
			}
			for (int[] p : look.tailUp() ? WALK_TAIL_UP : WALK_TAIL_DOWN) {
				grid[HEADROOM + p[0]][p[1]] = 'T';
			}
		} else {
			if (pose != Pose.BAT) {
				for (int[] p : look.tailUp() ? TAIL_UP : TAIL_DOWN) {
					grid[HEADROOM + p[0]][p[1]] = 'T';
				}
			} else {
				// Right paw swiping out to the side
				grid[HEADROOM + 14][9] = 'B';
				grid[HEADROOM + 14][10] = 'B';
				grid[HEADROOM + 11][13] = 'B';
				grid[HEADROOM + 10][14] = 'F';
				grid[HEADROOM + 10][15] = 'F';
			}
			if (pose == Pose.SCARED) {
				// Ears flattened out to the sides
				for (int c = 0; c < width; c++) {
					grid[HEADROOM][c] = '.';
					grid[HEADROOM + 1][c] = '.';
				}
				grid[HEADROOM + 2][2] = 'B';
				grid[HEADROOM + 2][3] = 'B';
				grid[HEADROOM + 3][0] = 'B';
				grid[HEADROOM + 3][1] = 'B';
				grid[HEADROOM + 2][10] = 'B';
				grid[HEADROOM + 2][11] = 'B';
				grid[HEADROOM + 3][12] = 'B';
				grid[HEADROOM + 3][13] = 'B';
			}
		}
		applyFace(grid, pose, look);
		look.accessory().paint(grid, HEADROOM, pose.walking());

		if (look.facingLeft()) {
			for (char[] row : grid) {
				for (int i = 0; i < width / 2; i++) {
					char tmp = row[i];
					row[i] = row[width - 1 - i];
					row[width - 1 - i] = tmp;
				}
			}
		}

		int[][] colors = new int[rows][width];
		for (int r = 0; r < rows; r++) {
			for (int c = 0; c < width; c++) {
				colors[r][c] = colorOf(grid[r][c], look, r - HEADROOM, look.facingLeft() ? width - 1 - c : c, pose, now);
			}
		}

		int top = -HEADROOM * scale;
		int outline = 0xFF000000 | look.coat().outline;
		for (int r = -1; r <= rows; r++) {
			for (int c = -1; c <= width; c++) {
				if (filled(colors, r, c)) {
					continue;
				}
				if (filled(colors, r - 1, c) || filled(colors, r + 1, c) || filled(colors, r, c - 1) || filled(colors, r, c + 1)) {
					graphics.fill(c * scale, top + r * scale, c * scale + scale, top + r * scale + scale, outline);
				}
			}
		}
		for (int r = 0; r < rows; r++) {
			for (int c = 0; c < width; c++) {
				if (colors[r][c] != -1) {
					graphics.fill(c * scale, top + r * scale, c * scale + scale, top + r * scale + scale, 0xFF000000 | colors[r][c]);
				}
			}
		}
	}

	private static boolean filled(int[][] colors, int r, int c) {
		return r >= 0 && r < colors.length && c >= 0 && c < colors[0].length && colors[r][c] != -1;
	}

	/** Eyes, mouth and tears, as grid letters: L is an eye line, K a pupil, S a sparkle, M mouth, R a tear. */
	private static void applyFace(char[][] grid, Pose pose, Look look) {
		int h = HEADROOM;
		if (pose.walking()) {
			int r = h + 3;
			int c = 15;
			grid[r][c] = switch (look.eyes()) {
				case CLOSED, HAPPY, SAD -> 'L';
				case STARS -> 'S';
				default -> 'E';
			};
			if (look.mouthOpen()) {
				grid[h + 5][16] = 'M';
			}
			return;
		}
		for (int c : new int[] {3, 9}) {
			int r = h + 4;
			switch (look.eyes()) {
				case OPEN -> {
				}
				case CLOSED -> {
					clearEye(grid, r, c);
					grid[r + 1][c] = 'L';
					grid[r + 1][c + 1] = 'L';
				}
				case HAPPY -> {
					// ^ ^
					clearEye(grid, r, c);
					grid[r + 1][c - 1] = 'L';
					grid[r][c] = 'L';
					grid[r][c + 1] = 'L';
					grid[r + 1][c + 2] = 'L';
				}
				case SAD -> {
					// Droopy, sloping down to the outside
					clearEye(grid, r, c);
					grid[r][c == 3 ? c + 1 : c] = 'L';
					grid[r + 1][c == 3 ? c : c + 1] = 'L';
				}
				case STARS -> {
					grid[r][c] = 'S';
					grid[r][c + 1] = 'W';
					grid[r + 1][c] = 'S';
					grid[r + 1][c + 1] = 'S';
				}
				case WIDE -> {
					grid[r][c] = 'W';
					grid[r][c + 1] = 'W';
					grid[r + 1][c] = 'K';
					grid[r + 1][c + 1] = 'W';
				}
				case LOOK_LEFT, LOOK_RIGHT -> {
					// Narrowed and focused: just the lower half, pupil to one side
					grid[r][c] = 'B';
					grid[r][c + 1] = 'B';
					boolean left = look.eyes() == Eyes.LOOK_LEFT;
					grid[r + 1][c] = left ? 'K' : 'E';
					grid[r + 1][c + 1] = left ? 'E' : 'K';
				}
			}
		}
		if (look.mouthOpen()) {
			grid[h + 7][6] = 'M';
			grid[h + 7][7] = 'M';
		}
		if (look.tear()) {
			grid[h + 6][3] = 'R';
			grid[h + 7][3] = 'R';
		}
	}

	private static void clearEye(char[][] grid, int r, int c) {
		grid[r][c] = 'B';
		grid[r][c + 1] = 'B';
		grid[r + 1][c] = 'B';
		grid[r + 1][c + 1] = 'B';
	}

	/** RGB for a grid letter, or -1 for empty. {@code r, c} are art coordinates (r can be negative for hats). */
	private static int colorOf(char type, Look look, int r, int c, Pose pose, long now) {
		Coat coat = look.coat();
		return switch (type) {
			case '.' -> -1;
			case 'B', 'D', 'C', 'F', 'T' -> coat.fur(type, r, c, pose.walking(), now);
			case 'P' -> r >= 4 ? 0xFF6FA0 : coat == Coat.SIAMESE ? 0x6A4A3A : 0xFF8FB8;
			case 'E' -> coat.eye;
			case 'W' -> 0xFFFFFF;
			case 'K' -> 0x111111;
			case 'L' -> coat.line();
			case 'S' -> (now / 120) % 2 == 0 ? 0xFF4FA3 : 0xFFD23A;
			case 'M' -> 0xA0284A;
			case 'R' -> 0x6AB8FF;
			default -> Accessory.color(type, now);
		};
	}

	/** Fur colors and patterns. */
	public enum Coat {
		BLACK("Nori", "Black", 0x26232B, 0x1A171E, 0x3A3540, 0x6A5470, 0xC8F25A, 0),
		PINK("Sakura", "Pink", 0xFF8FC4, 0xE86AA6, 0xFFD0E6, 0x5A1F3C, 0x3BA3FF, 0),
		ORANGE("Mango", "Orange", 0xF29A3A, 0xD47A22, 0xFFE2C0, 0x4A2A10, 0x6CD45A, 0),
		WHITE("Aika", "White", 0xF4F2F0, 0xD8D4D0, 0xFFFFFF, 0x4A4A55, 0x4AA8FF, 0),
		GRAY("Lumi", "Gray", 0x8A8A96, 0x6E6E7A, 0xC4C4CC, 0x2A2A33, 0xFFD23A, 0),
		TABBY("Biscuit", "Tabby", 0xE8913A, 0xC8742A, 0xFFE2C0, 0x4A2A10, 0x6CD45A, 4),
		CALICO("Pippa", "Calico", 0xF6F2EC, 0xDAD4CC, 0xFFFFFF, 0x3A3030, 0xE0A030, 8),
		TUXEDO("Oreo", "Tuxedo", 0x1E1C22, 0x141216, 0xF4F4F4, 0x5A5A66, 0x8AE05A, 12),
		SIAMESE("Suki", "Siamese", 0xF0E2C8, 0xD8C8AA, 0xFFF6E6, 0x3A2A20, 0x4A9CFF, 15),
		RAINBOW("Prism", "Rainbow", 0xFF8FC4, 0xE070A8, 0xFFFFFF, 0x3A2048, 0xFFFFFF, 20),
		// Seasonal: unlocked by playing during a SkyBlock event, not by level
		PUMPKIN("Jack", "Pumpkin", 0xF07A1A, 0xC85A10, 0xFFC060, 0x2A1408, 0xB0FF3A, Integer.MAX_VALUE),
		FROST("Yuki", "Frost", 0xDCEFFF, 0xB0D4F0, 0xFFFFFF, 0x3A5A7A, 0x7AE0FF, Integer.MAX_VALUE);

		/** The level of a coat that's unlocked by an event instead. */
		public static final int SEASONAL = Integer.MAX_VALUE;

		public boolean seasonal() {
			return level == SEASONAL;
		}

		/** The cat's name in this coat. */
		public final String nickname;
		/** What the coat is (White, Tabby, ...). */
		public final String label;
		final int body;
		final int shade;
		final int tuft;
		final int outline;
		final int eye;
		/** Kitty level needed to wear it (0 for the starter coats). */
		public final int level;

		Coat(String nickname, String label, int body, int shade, int tuft, int outline, int eye, int level) {
			this.nickname = nickname;
			this.label = label;
			this.body = body;
			this.shade = shade;
			this.tuft = tuft;
			this.outline = outline;
			this.eye = eye;
			this.level = level;
		}

		int line() {
			return this == BLACK || this == TUXEDO ? 0x8A7090 : outline;
		}

		int fur(char type, int r, int c, boolean walking, long now) {
			int base = switch (type) {
				case 'D' -> shade;
				case 'C', 'F' -> tuft;
				default -> body;
			};
			switch (this) {
				case TABBY -> {
					boolean stripe = walking ? r >= 6 && r <= 8 && c >= 3 && c <= 13 && c % 3 == 0 || r == 2 && c % 2 == 0 && c >= 12
							: r >= 9 && r <= 13 && r % 2 == 1 && (c <= 3 || c >= 10) || r == 3 && c >= 5 && c <= 8 && c % 2 == 1
									|| r == 2 && (c == 6 || c == 7) || type == 'T' && (r + c) % 2 == 0;
					return stripe && type != 'C' && type != 'F' ? 0xB0601C : base;
				}
				case CALICO -> {
					if (type == 'C' || type == 'F') {
						return base;
					}
					int patch = Math.floorMod((Math.floorDiv(r, 3) * 7 + Math.floorDiv(c, 4) * 13), 5);
					return patch == 0 ? 0xE8913A : patch == 2 ? 0x2A2628 : base;
				}
				case TUXEDO -> {
					boolean white = type == 'C' || type == 'F'
							|| (walking ? r >= 5 && r <= 7 && c >= 13 : r >= 6 && r <= 8 && c >= 4 && c <= 9);
					return white ? 0xF4F4F4 : base;
				}
				case SIAMESE -> {
					// Dark points: ears, face mask, paws and tail
					boolean point = type == 'F' || type == 'T'
							|| (walking ? r <= 1 || r >= 3 && r <= 4 && c >= 15 : r <= 1 || r >= 4 && r <= 7 && c >= 4 && c <= 9);
					return point ? 0x5A4030 : base;
				}
				case PUMPKIN -> {
					// Pumpkin ribs down the body, and a glowing stem tuft
					if (type == 'C' || type == 'F') {
						return base;
					}
					return c % 4 == 1 ? 0xB04E0C : base;
				}
				case FROST -> {
					// Frost sparkles that twinkle across the fur
					if (type != 'C' && type != 'F' && Math.floorMod(r * 7 + c * 13 + (int) (now / 260), 29) == 0) {
						return 0xFFFFFF;
					}
					return base;
				}
				case RAINBOW -> {
					float hue = ((now / 30F + c * 9 + r * 5) % 360) / 360F;
					float value = type == 'D' ? 0.8F : 1F;
					return type == 'C' || type == 'F' ? Mth.hsvToRgb(hue, 0.2F, 1F) : Mth.hsvToRgb(hue, 0.45F, value);
				}
				default -> {
					return base;
				}
			}
		}
	}

	/** Head accessories, painted as letters into the grid. */
	public enum Accessory {
		NONE("None", "", new String[0], 0, 0),
		BOW("Bow", "Level 2", new String[] {"bb.bb", "bBBBb", "bb.bb"}, 10, 0),
		WIZARD_HAT("Wizard Hat", "Level 6", new String[] {
				"......vv......",
				"......vy......",
				".....vvvv.....",
				".....vvvv.....",
				"....vvyvvv....",
				"....vvvvvv....",
				".VVVVVVVVVVVV.",
		}, 0, -6),
		WITCH_HAT("Witch Hat", "Level 10", new String[] {
				"........nn....",
				".......nn.....",
				"......nnn.....",
				".....nnnn.....",
				".....pppp.....",
				"nnnnnnnnnnnnnn",
		}, 0, -5),
		CROWN("Crown", "A RNGesus drop", new String[] {
				"...g..gg..g...",
				"...gggggggg...",
				"...grgguggr...",
		}, 0, -3),
		NECRON_HELMET("Necron Helmet", "A Necron drop", new String[] {
				"...hhhhhhhh...",
				"..hhhhhhhhhh..",
				".hhhhhhhhhhhh.",
				".hjjjjjjjjjjh.",
				"hh..........hh",
		}, 0, -3),
		SANTA_HAT("Santa Hat", "Play during the Season of Jerry", new String[] {
				"..........ww..",
				".........qq...",
				"........qqq...",
				".......qqqq...",
				".....qqqqqq...",
				"..wwwwwwwwww..",
		}, 0, -5);

		public final String label;
		/** How it's unlocked, for the wardrobe. */
		public final String requirement;
		private final String[] art;
		private final int col;
		private final int row;

		Accessory(String label, String requirement, String[] art, int col, int row) {
			this.label = label;
			this.requirement = requirement;
			this.art = art;
			this.col = col;
			this.row = row;
		}

		/** Kitty level needed, or 0 if unlocked another way (or free). */
		public int level() {
			return switch (this) {
				case BOW -> 2;
				case WIZARD_HAT -> 6;
				case WITCH_HAT -> 10;
				default -> 0;
			};
		}

		void paint(char[][] grid, int headroom, boolean walking) {
			// Hats are 14 wide, centered on the sitting head; the walking head is 7 columns further right.
			// The bow sits on the right ear.
			int shift = walking ? this == BOW ? 4 : 7 : 0;
			for (int r = 0; r < art.length; r++) {
				for (int c = 0; c < art[r].length(); c++) {
					char ch = art[r].charAt(c);
					int gr = headroom + row + r;
					int gc = col + c + shift;
					if (ch != '.' && gr >= 0 && gr < grid.length && gc >= 0 && gc < grid[0].length) {
						grid[gr][gc] = ch;
					}
				}
			}
		}

		static int color(char type, long now) {
			return switch (type) {
				case 'b' -> 0xFF5FA8;
				case 'B' -> 0xD0307A;
				case 'v' -> 0x6A3AC8;
				case 'V' -> 0x4A2898;
				case 'y' -> (now / 400) % 2 == 0 ? 0xFFE04A : 0xFFFFFF;
				case 'n' -> 0x1A1420;
				case 'p' -> 0x9B59F5;
				case 'g' -> 0xFFC233;
				case 'r' -> 0xE0303A;
				case 'u' -> 0x3F8CFF;
				case 'h' -> 0x2B1B3A;
				case 'j' -> 0xB05CFF;
				case 'q' -> 0xD8263A;
				case 'w' -> 0xF6F6F6;
				default -> 0xFF00FF;
			};
		}
	}
}
