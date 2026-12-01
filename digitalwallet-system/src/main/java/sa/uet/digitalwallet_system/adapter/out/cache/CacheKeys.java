package sa.uet.digitalwallet_system.adapter.out.cache;

public final class CacheKeys {
    private CacheKeys() {}
    public static String walletIdOfUser(Long userId) {return "wallet:user:" + userId;}
    public static String wallet(Long walletId) {return "wallet:" + walletId;}
    public static String banks(Long walletId) {return "banks:" + walletId;}
}
