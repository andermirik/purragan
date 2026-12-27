package dev.univ.nyanplay;
public class NetworkUiSmoke {
 public static void main(String[] args) {
  NetworkUi ready=NetworkUi.view(1,1,1,NetworkUi.READY,false,true,"technical history");
  assert ready.title.equals("Точка работает") && ready.good && !ready.enabled;
  assert ready.button.equals("Применено") && !ready.detail.contains("technical");
  NetworkUi pending=NetworkUi.view(0,1,1,NetworkUi.READY,false,true,"");
  assert pending.title.equals("Изменения не применены") && pending.enabled && !pending.good;
  NetworkUi error=NetworkUi.view(1,1,1,NetworkUi.ERROR,false,false,"Отказ Android");
  assert error.detail.equals("Отказ Android") && error.button.equals("Повторить") && !error.good;
  assert !NetworkUi.view(1,1,1,NetworkUi.READY,false,false,"").good;
  assert !NetworkUi.view(0,0,1,NetworkUi.READY,false,true,"").good;
  assert !NetworkUi.view(1,1,1,NetworkUi.READY,false,false,"Точка работает").detail.contains("работает");
  assert !NetworkUi.view(0,0,1,NetworkUi.UNKNOWN,false,true,"Точка работает").detail.contains("работает");
  NetworkUi checking=NetworkUi.view(1,1,1,NetworkUi.CHECKING,true,true,"old success");
  assert !checking.enabled && checking.button.equals("Проверяю…") && !checking.good;
  assert !NetworkUi.view(1,1,1,NetworkUi.APPLYING,true,true,"working").enabled;
  assert NetworkUi.view(2,2,1,NetworkUi.READY,false,true,"").button.equals("Открыть подключение");
  System.out.println("OK network UI: pending, checking, applying, verified profile, error/retry, stale result, AP down, iPhone");
 }
}
