package jku.pr_dke.mymakrochef.ai;

/** Die Rolle einer Nachricht im Kontext des Modells. */
public enum Role {
    SYSTEM("system"), USER("user"), ASSISTANT("assistant"), TOOL("tool");

    private final String apiName;

    Role(String apiName) {
        this.apiName = apiName;
    }

    /** Der Name der Rolle in der API, z. B. "user". */
    public String apiName() {
        return apiName;
    }
}
