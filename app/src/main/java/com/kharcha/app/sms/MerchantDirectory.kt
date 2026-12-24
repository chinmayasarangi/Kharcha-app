package com.kharcha.app.sms

import com.kharcha.app.data.Repository

/**
 * Businesses that show up in Indian bank / UPI / card SMS, with the name to show and the category they belong in.
 * So a new SMS is categorised on any phone without the user teaching it first.
 * The user's own choices (learned merchant rules) always win over this list.
 */
object MerchantDirectory {
    class Vendor(val name: String, val category: String, val sub: String?, vararg val keys: String)

    private fun v(name: String, category: String, sub: String?, vararg keys: String) = Vendor(name, category, sub, *keys)

    private const val FOOD = "Grocery/Food"
    private const val FOOD_SUB = "Food Ordering"
    private const val GROC_SUB = "Monthly Grocery"

    val vendors: List<Vendor> = listOf(
        // Food
        v("Swiggy", FOOD, FOOD_SUB, "swiggy"),
        v("Zomato", FOOD, FOOD_SUB, "zomato", "eternal"),
        v("EatSure", FOOD, FOOD_SUB, "eatsure"),
        v("Domino's", FOOD, FOOD_SUB, "dominos"),
        v("KFC", FOOD, FOOD_SUB, "kfc"),
        v("McDonald's", FOOD, FOOD_SUB, "mcdonald"),
        v("Burger King", FOOD, FOOD_SUB, "burgerking"),
        // Groceries
        v("BigBasket", FOOD, GROC_SUB, "bigbasket"),
        v("Blinkit", FOOD, GROC_SUB, "blinkit", "blinkmerce"),
        v("Zepto", FOOD, GROC_SUB, "zepto", "kiranakart"),
        v("Instamart", FOOD, GROC_SUB, "instamart"),
        v("DMart", FOOD, GROC_SUB, "dmart", "avenuesupermarts"),
        v("JioMart", FOOD, GROC_SUB, "jiomart"),
        v("Reliance Retail", FOOD, GROC_SUB, "reliancefresh", "relianceretail", "reliancesmart"),
        v("Fruit vendor", FOOD, GROC_SUB, "fruitvendor"),
        // Fuel and travel
        v("BPCL", "Transportation", "Petrol", "bpcl", "bharatpetroleum"),
        v("HP Pay", "Transportation", "Petrol", "hppay", "hpcl"),
        v("Indian Oil", "Transportation", "Petrol", "indianoil", "iocl"),
        v("Shell", "Transportation", "Petrol", "shellfuel", "shellindia"),
        v("Petrol pump", "Transportation", "Petrol", "petrolpump", "fuels", "filling station", "fillingstation", "petroleum"),
        v("Toll plaza", "Transportation", "Extra", "tollplaza"),
        v("FASTag", "Transportation", "Extra", "fastag"),
        v("Uber", "Transportation", "Extra", "uber"),
        v("Ola", "Transportation", "Extra", "olacabs"),
        v("Rapido", "Transportation", "Extra", "rapido"),
        v("Agoda", "Travel", "Travel", "agoda"),
        v("Goibibo", "Travel", "Travel", "goibibo"),
        v("Cleartrip", "Travel", "Travel", "cleartrip"),
        v("ConfirmTkt", "Travel", "Travel", "confirmtkt"),
        v("IRCTC", "Travel", "Travel", "irctc"),
        v("MakeMyTrip", "Travel", "Travel", "makemytrip"),
        v("RedBus", "Travel", "Travel", "redbus"),
        v("Flight (SmartBuy)", "Travel", "Travel", "flightviasmartbuy"),
        // Shopping
        v("Amazon", "Shopping & Leisure", "Shopping", "amazon"),
        v("Flipkart", "Shopping & Leisure", "Shopping", "flipkart"),
        v("Myntra", "Shopping & Leisure", "Shopping", "myntra"),
        v("Ajio", "Shopping & Leisure", "Shopping", "ajio"),
        v("Nykaa", "Shopping & Leisure", "Shopping", "nykaa"),
        v("Meesho", "Shopping & Leisure", "Shopping", "meesho"),
        v("Reliance Trends", "Shopping & Leisure", "Shopping", "reliancetrends"),
        v("Hypercity", "Shopping & Leisure", "Shopping", "hypercity"),
        v("Vishal Mega Mart", "Shopping & Leisure", "Shopping", "vishalmegamart"),
        v("BookMyShow", "Shopping & Leisure", "Entertainment", "bookmyshow", "bookmysho"),
        v("Times Prime", "Shopping & Leisure", "OTT", "timesprime"),
        v("Netflix", "Shopping & Leisure", "OTT", "netflix"),
        v("Hotstar", "Shopping & Leisure", "OTT", "hotstar"),
        v("Prime Video", "Shopping & Leisure", "OTT", "primevideo"),
        v("Spotify", "Shopping & Leisure", "OTT", "spotify"),
        v("Claude", "Studies", "Studies", "claudeai", "anthropic"),
        // Health
        v("Apollo Pharmacy", "Medical Expenses", "Consultation", "apollo"),
        v("PharmEasy", "Medical Expenses", "Consultation", "pharmeasy"),
        v("Tata 1mg", "Medical Expenses", "Consultation", "1mg"),
        v("MedPlus", "Medical Expenses", "Consultation", "medplus"),
        // Home, bills, recharges
        v("Airtel", "Bills/Recharges", "Bills", "bhartiairtel", "airtel"),
        v("Jio", "Bills/Recharges", "Bills", "jiorecharge", "jioprepaid", "jiopostpaid", "reliancejio"),
        v("BSNL", "Bills/Recharges", "Bills", "bsnl"),
        v("Electricity bill", "Electricity", "Electricity Bill", "electricitybill", "bescom"),
        v("MyGate", "Maintenance", "Maintain", "mygate"),
        v("NoBroker", "Maintenance", "Maintain", "nobroker"),
        v("Urban Company", "Parlor/Salon", null, "urbanclap", "urbancompany"),
        // Money
        v("Zerodha", "Investments & Insurance", "MF & PPF", "zerodha"),
        v("Groww", "Investments & Insurance", "MF & PPF", "groww"),
        v("LIC", "Investments & Insurance", "Life Insurance", "licnew", "licindia"),
        v("GoDigit Insurance", "Investments & Insurance", "Life Insurance", "godigit"),
        v("Policybazaar", "Investments & Insurance", "Life Insurance", "policybazaar"),
        v("GrayQuest (school fees)", "School Expenses", "School Fees", "grayquest"),
    )

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** The vendor a merchant string names, if it is in the list. */
    fun find(merchant: String): Vendor? {
        val m = norm(merchant)
        if (m.length < 3) return null
        return vendors.firstOrNull { v -> v.keys.any { k -> norm(k).let { it.isNotEmpty() && m.contains(it) } } }
    }

    /** The cleaner name for a known vendor ("ETERNAL LIMITED" -> "Zomato"), else the name as given. */
    fun displayName(merchant: String): String = find(merchant)?.name ?: merchant

    /** Same normalisation as learned rules use, kept here so tests can rely on it. */
    @Suppress("unused") fun key(merchant: String) = Repository.merchantKey(merchant)
}
