Скопируйте сюда jar-файлы С ВАШЕГО СЕРВЕРА (папка plugins) и ПЕРЕИМЕНУЙТЕ ровно так:
  PlayerPoints.jar
  PlaceholderAPI.jar
  WorldEdit.jar        (подойдёт и FastAsyncWorldEdit — просто переименуйте в WorldEdit.jar)
Они нужны только для компиляции (scope=system), в итоговый плагин не попадают.
Сборка:  mvn clean package   -> target/MirageEndEvent-0.1.jar
