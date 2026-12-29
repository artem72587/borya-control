package ua.borya.control;

import java.util.List;
import java.util.regex.Pattern;

/** Розбір відповіді сервера про регіон під ногами. */
final class Region {
    private static final Pattern NONE = Pattern.compile(
            "not standing in|no regions? (here|found)|__global__|нет регион|регион(ов)? не найден"
                    + "|не (находитесь|стоите) (ни )?в[^.]*регион|немає регіон|не в регіоні");
    private static final Pattern INFO = Pattern.compile("owners?\\b|members?\\b|владел|участник|власник|учасник");

    private Region() {
    }

    /** @return true - копати можна, false - чужий регіон, null - відповідь незрозуміла */
    static Boolean allowed(List<String> reply, String name) {
        Pattern self = Pattern.compile("(?<![a-z0-9_])" + Pattern.quote(name.toLowerCase()) + "(?![a-z0-9_])");
        boolean info = false;
        for (String line : reply) {
            String text = line.toLowerCase();
            info |= INFO.matcher(text).find();
            if (info && self.matcher(text).find()) return true;
        }
        if (info) return false;
        boolean none = reply.stream().anyMatch(line -> NONE.matcher(line.toLowerCase()).find());
        return none ? true : null;
    }
}
