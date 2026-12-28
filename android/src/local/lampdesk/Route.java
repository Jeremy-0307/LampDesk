package local.lampdesk;

enum Route {
  WAIT,
  ADVERTISING,
  WRITES;

  static Route select(
      boolean searching,
      boolean hasMac,
      boolean subscribed,
      boolean bonded,
      boolean link2M,
      int mtu,
      int advertisingLimit) {
    if (searching || (hasMac && !subscribed)) return WAIT;
    if (hasMac && !bonded && link2M && mtu >= 51) return WRITES;
    return advertisingLimit >= 66 ? ADVERTISING : WAIT;
  }
}
