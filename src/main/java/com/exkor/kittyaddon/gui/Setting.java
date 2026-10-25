package com.exkor.kittyaddon.gui;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** A module setting shown when the module is expanded in the click GUI. */
public sealed interface Setting {
	String name();

	String description();

	/** On/off, drawn as a checkbox. */
	record Bool(String name, String description, Supplier<Boolean> getter, Consumer<Boolean> setter) implements Setting {
		public void toggle() {
			setter.accept(!getter.get());
		}
	}

	/** One of a fixed set of values; left click cycles forward, right click back. */
	record Choice<T>(String name, String description, List<T> values, Supplier<T> getter, Consumer<T> setter,
			Function<T, String> label) implements Setting {
		public void cycle(int direction) {
			int index = Math.max(values.indexOf(getter.get()), 0);
			setter.accept(values.get(Math.floorMod(index + direction, values.size())));
		}

		public String valueLabel() {
			return label.apply(getter.get());
		}
	}

	/** An RGB color, picked with a hue bar and a saturation / brightness square that opens under it. */
	record ColorPick(String name, String description, IntSupplier getter, IntConsumer setter) implements Setting {
	}

	/** A number dragged on a slider, snapped to {@code step}. */
	record Number(String name, String description, double min, double max, double step, DoubleSupplier getter,
			DoubleConsumer setter, Function<Double, String> format) implements Setting {
		public double fraction() {
			return (getter.getAsDouble() - min) / (max - min);
		}

		public void setFraction(double fraction) {
			double raw = min + Math.clamp(fraction, 0, 1) * (max - min);
			setter.accept(Math.clamp(Math.round(raw / step) * step, min, max));
		}
	}
}
