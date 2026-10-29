package com.exkor.kittyaddon.skyblock;

import java.math.BigDecimal;
import java.math.MathContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.exkor.kittyaddon.KittyAddon;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.util.Util;

/**
 * Live item prices, refreshed in the background every 10 minutes:
 * <ul>
 * <li>Hypixel bazaar (official API, no key needed): instant-sell price, or instant-buy if nobody's buying</li>
 * <li>Lowest BIN from lb.tricked.pro, with sky.coflnet.com filling gaps (mainly pets)</li>
 * </ul>
 */
public final class Prices {
	private static final String BAZAAR = "https://api.hypixel.net/v2/skyblock/bazaar";
	private static final String[] LOWEST_BIN = {"https://lb.tricked.pro/lowestbins", "https://sky.coflnet.com/api/prices/neu"};
	private static final long REFRESH_MS = 10 * 60 * 1000;
	private static final long RETRY_MS = 60 * 1000;

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private static volatile Map<String, Double> bazaar = Map.of();
	/** Instant-buy prices, for what something costs rather than what it sells for. */
	private static volatile Map<String, Double> bazaarBuy = Map.of();
	private static volatile Map<String, Double> lowestBin = Map.of();
	private static long nextRefreshMs;
	private static boolean refreshing;

	private Prices() {
	}

	/** Price in coins for a SkyBlock item id like "NECRON_HANDLE", "SMITE;6" or "ENDER_DRAGON;4", or {@code null}. */
	public static Double get(String id) {
		refreshIfStale();
		if (id == null || id.isEmpty()) {
			return null;
		}
		Double price = bazaar.get(id);
		if (price == null) {
			// Bazaar lists enchanted books as ENCHANTMENT_SMITE_6
			price = bazaar.get("ENCHANTMENT_" + id.replace(';', '_'));
		}
		return price != null ? price : lowestBin.get(id);
	}

	/**
	 * What buying the item costs: the bazaar instant-buy price, else the lowest BIN, else {@code null}. Books use
	 * their bazaar id like in {@link #get}.
	 */
	public static Double buy(String id) {
		refreshIfStale();
		if (id == null || id.isEmpty()) {
			return null;
		}
		Double price = bazaarBuy.get(id);
		if (price == null) {
			price = bazaarBuy.get("ENCHANTMENT_" + id.replace(';', '_'));
		}
		return price != null ? price : lowestBin.get(id);
	}

	public static synchronized void refreshIfStale() {
		if (refreshing || Util.getMillis() < nextRefreshMs) {
			return;
		}
		refreshing = true;
		CompletableFuture<Map<String, Double>> bazaarFuture = fetch(BAZAAR).thenApply(Prices::parseBazaar);
		CompletableFuture<Map<String, Double>> binFuture = fetch(LOWEST_BIN[0]).thenApply(Prices::parseFlat)
				.thenCombine(fetch(LOWEST_BIN[1]).thenApply(Prices::parseFlat), (primary, fallback) -> {
					Map<String, Double> merged = new HashMap<>(fallback);
					merged.putAll(primary);
					return merged;
				});

		bazaarFuture.thenAcceptBoth(binFuture, (bz, bin) -> {
			if (!bz.isEmpty()) {
				bazaar = bz;
			}
			if (!bin.isEmpty()) {
				lowestBin = bin;
			}
			KittyAddon.LOGGER.info("Loaded prices: {} bazaar, {} lowest BIN", bz.size(), bin.size());
		}).whenComplete((ignored, error) -> {
			synchronized (Prices.class) {
				boolean ok = error == null && !bazaar.isEmpty();
				nextRefreshMs = Util.getMillis() + (ok ? REFRESH_MS : RETRY_MS);
				refreshing = false;
			}
		});
	}

	private static CompletableFuture<String> fetch(String url) {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofSeconds(20))
				.header("User-Agent", "KittyAddon")
				.build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
				.thenApply(response -> response.statusCode() == 200 ? response.body() : null)
				.exceptionally(error -> {
					KittyAddon.LOGGER.warn("Price fetch from {} failed: {}", url, error.toString());
					return null;
				});
	}

	private static Map<String, Double> parseBazaar(String body) {
		Map<String, Double> prices = new HashMap<>();
		Map<String, Double> buyPrices = new HashMap<>();
		if (body == null) {
			return prices;
		}
		try {
			JsonObject products = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("products");
			for (Map.Entry<String, JsonElement> product : products.entrySet()) {
				JsonObject quick = product.getValue().getAsJsonObject().getAsJsonObject("quick_status");
				double sell = quick.get("sellPrice").getAsDouble();
				double buy = quick.get("buyPrice").getAsDouble();
				double price = sell > 0 ? sell : buy;
				if (price > 0) {
					prices.put(product.getKey(), price);
				}
				if (buy > 0) {
					buyPrices.put(product.getKey(), buy);
				}
			}
			if (!buyPrices.isEmpty()) {
				bazaarBuy = buyPrices;
			}
		} catch (Exception e) {
			KittyAddon.LOGGER.warn("Couldn't parse bazaar prices", e);
		}
		return prices;
	}

	private static Map<String, Double> parseFlat(String body) {
		Map<String, Double> prices = new HashMap<>();
		if (body == null) {
			return prices;
		}
		try {
			JsonParser.parseString(body).getAsJsonObject().entrySet()
					.forEach(entry -> prices.put(entry.getKey(), entry.getValue().getAsDouble()));
		} catch (Exception e) {
			KittyAddon.LOGGER.warn("Couldn't parse lowest BIN prices", e);
		}
		return prices;
	}

	/** 389000000 -> "389M", 1234567890 -> "1.23B", 22259 -> "22.3k". */
	public static String formatCoins(double coins) {
		String[] suffixes = {"", "k", "M", "B", "T"};
		BigDecimal value = new BigDecimal(coins).round(new MathContext(3));
		int index = 0;
		// Divide after rounding so 999,950 becomes "1M" rather than "1000k"
		while (value.compareTo(BigDecimal.valueOf(1000)) >= 0 && index < suffixes.length - 1) {
			value = value.divide(BigDecimal.valueOf(1000)).round(new MathContext(3));
			index++;
		}
		return value.stripTrailingZeros().toPlainString() + suffixes[index];
	}
}
