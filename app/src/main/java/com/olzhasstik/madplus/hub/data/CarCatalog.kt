package com.olzhasstik.madplus.hub.data

import kotlin.math.roundToInt














object CarCatalog {

    const val RPM_MULTIPLIER = 3f

    enum class CarClass(val label: String) {
        F1_1975("F1 '75"),
        F1_1991("F1 '91"),
        F1_2004("F1 '04"),
        F1_2021("F1 '21"),
        GT3("GT3"),
        HYPERCAR("Hypercar"),
        PORSCHE("Porsche"),
        SAFETY_CAR("Safety Car"),
    }

    data class Car(val id: Int, val name: String, val carClass: CarClass)

    private val cars: Map<Int, Car> = listOf(
        Car(29, "F1 1975", CarClass.F1_1975),
        Car(5, "F1 1991", CarClass.F1_1991),
        Car(41, "F1 2004", CarClass.F1_2004),
        Car(46, "F1 2004 (car 46)", CarClass.F1_2004),
        Car(49, "F1 2004 (car 49)", CarClass.F1_2004),
        Car(129, "F1 2021", CarClass.F1_2021),

        Car(73, "Mercedes-AMG GT3", CarClass.GT3),
        Car(80, "Aston Martin GT3", CarClass.GT3),
        Car(87, "Lamborghini GT3", CarClass.GT3),
        Car(100, "Porsche GT3", CarClass.GT3),
        Car(113, "BMW M4", CarClass.GT3),

        Car(82, "Hypercar", CarClass.HYPERCAR),

        Car(105, "Porsche 911 (992)", CarClass.PORSCHE),
        Car(137, "Porsche PC", CarClass.PORSCHE),

        // community-supplied ids: F1 1991
        Car(2, "F1 1991 (car 2)", CarClass.F1_1991),
        Car(7, "F1 1991 (car 7)", CarClass.F1_1991),
        Car(9, "F1 1991 (car 9)", CarClass.F1_1991),
        Car(10, "F1 1991 (car 10)", CarClass.F1_1991),
        Car(11, "F1 1991 (car 11)", CarClass.F1_1991),
        Car(12, "F1 1991 (car 12)", CarClass.F1_1991),
        Car(13, "F1 1991 (car 13)", CarClass.F1_1991),
        Car(14, "F1 1991 (car 14)", CarClass.F1_1991),
        Car(15, "F1 1991 (car 15)", CarClass.F1_1991),
        Car(16, "F1 1991 (car 16)", CarClass.F1_1991),
        Car(17, "F1 1991 (car 17)", CarClass.F1_1991),
        Car(18, "F1 1991 (car 18)", CarClass.F1_1991),
        Car(19, "F1 1991 (car 19)", CarClass.F1_1991),
        Car(20, "F1 1991 (car 20)", CarClass.F1_1991),
        Car(21, "F1 1991 (car 21)", CarClass.F1_1991),
        Car(22, "F1 1991 (car 22)", CarClass.F1_1991),
        Car(23, "F1 1991 (car 23)", CarClass.F1_1991),
        Car(24, "F1 1991 (car 24)", CarClass.F1_1991),

        // community-supplied ids: F1 2004
        Car(39, "F1 2004 (car 39)", CarClass.F1_2004),
        Car(40, "F1 2004 (car 40)", CarClass.F1_2004),
        Car(42, "F1 2004 (car 42)", CarClass.F1_2004),
        Car(43, "F1 2004 (car 43)", CarClass.F1_2004),
        Car(44, "F1 2004 (car 44)", CarClass.F1_2004),
        Car(45, "F1 2004 (car 45)", CarClass.F1_2004),
        Car(47, "F1 2004 (car 47)", CarClass.F1_2004),
        Car(48, "F1 2004 (car 48)", CarClass.F1_2004),

        // community-supplied ids: F1 1975
        Car(26, "F1 1975 (car 26)", CarClass.F1_1975),
        Car(28, "F1 1975 (car 28)", CarClass.F1_1975),
        Car(30, "F1 1975 (car 30)", CarClass.F1_1975),
        Car(31, "F1 1975 (car 31)", CarClass.F1_1975),
        Car(32, "F1 1975 (car 32)", CarClass.F1_1975),
        Car(33, "F1 1975 (car 33)", CarClass.F1_1975),
        Car(34, "F1 1975 (car 34)", CarClass.F1_1975),
        Car(35, "F1 1975 (car 35)", CarClass.F1_1975),
        Car(36, "F1 1975 (car 36)", CarClass.F1_1975),
        Car(37, "F1 1975 (car 37)", CarClass.F1_1975),

        // community-supplied ids: F1 2021
        Car(122, "F1 2021 (car 122)", CarClass.F1_2021),

        // community-supplied ids: GT3
        Car(69, "GT3 (car 69)", CarClass.GT3),
        Car(70, "GT3 (car 70)", CarClass.GT3),
        Car(71, "GT3 (car 71)", CarClass.GT3),
        Car(74, "GT3 (car 74)", CarClass.GT3),
        Car(75, "GT3 (car 75)", CarClass.GT3),
        Car(76, "GT3 (car 76)", CarClass.GT3),
        Car(88, "GT3 (car 88)", CarClass.GT3),
        Car(91, "GT3 (car 91)", CarClass.GT3),
        Car(94, "GT3 (car 94)", CarClass.GT3),
        Car(95, "GT3 (car 95)", CarClass.GT3),
        Car(96, "GT3 (car 96)", CarClass.GT3),
        Car(97, "GT3 (car 97)", CarClass.GT3),
        Car(98, "GT3 (car 98)", CarClass.GT3),
        Car(110, "GT3 (car 110)", CarClass.GT3),
        Car(115, "GT3 (car 115)", CarClass.GT3),

        // community-supplied ids: Hypercar
        Car(84, "Hypercar (car 84)", CarClass.HYPERCAR),
        Car(142, "Hypercar (car 142)", CarClass.HYPERCAR),

        // community-supplied ids: Safety Car
        Car(3, "Safety Car (car 3)", CarClass.SAFETY_CAR),
        Car(25, "Safety Car (car 25)", CarClass.SAFETY_CAR),
    ).associateBy { it.id }

    /** Classes that make sense as a filter / benchmark class (the safety car is only identified, never raced). */
    val racingClasses: List<CarClass> get() = CarClass.entries.filter { it != CarClass.SAFETY_CAR }

    fun find(carId: Int?): Car? = carId?.let { cars[it] }

    fun displayRpm(rawRpm: Int): Int =
        (rawRpm.coerceAtLeast(0) * RPM_MULTIPLIER).roundToInt()

    fun displayRedline(rawRedline: Int): Int =
        (rawRedline.coerceAtLeast(0) * RPM_MULTIPLIER).roundToInt()

    
    fun label(carId: Int?): String = find(carId)?.name ?: carId?.let { "Car #$it" } ?: "Unknown car"

    val all: List<Car> get() = cars.values.sortedWith(compareBy({ it.carClass.ordinal }, { it.name }))
}
