package com.management.launcher;

/** Everything the launcher tells the operator, in Arabic first and English beside it. */
enum Message {
  PROGRAM("برنامج بطولة الكاراتيه", "Karate Championship"),
  STARTING("جارٍ تشغيل البرنامج، يرجى الانتظار…", "Starting the program, please wait…"),
  RUNNING("البرنامج يعمل.", "The program is running."),
  STOPPING("جارٍ إغلاق البرنامج، يرجى الانتظار…", "Closing the program, please wait…"),
  RUNNING_HINT(
      "لإيقاف البرنامج، انقر على أيقونته بجانب الساعة.",
      "To stop the program, click its icon near the clock."),
  OPEN_CONTROL("فتح شاشة التحكم", "Open the control screen"),
  STOP("إيقاف البرنامج", "Stop the program"),
  CONFIRM_STOP(
      "هل تريد إيقاف البرنامج؟ ستتوقف شاشة العرض وشاشة التحكم. البيانات محفوظة.",
      "Stop the program? The display and the control screen will stop working. The data is saved."),
  CLOSE("إغلاق", "Close"),
  CANCEL("إلغاء", "Cancel"),

  FIRST_ADMIN(
      "هذا أول تشغيل للبرنامج. اختر اسم مستخدم وكلمة مرور للمدير، واحفظهما في مكان آمن.",
      "This is the first start. Choose a username and a password for the administrator, and keep"
          + " them somewhere safe."),
  USERNAME("اسم المستخدم (بالأحرف الإنجليزية)", "Username"),
  PASSWORD("كلمة المرور", "Password"),
  REPEAT_PASSWORD("كلمة المرور مرة أخرى", "Password again"),
  SHOW_PASSWORD("إظهار كلمة المرور", "Show the password"),
  SAVE("حفظ ومتابعة", "Save and continue"),
  USERNAME_INVALID(
      "اسم المستخدم: من 1 إلى 64 من الأحرف الإنجليزية أو الأرقام أو . _ - وبدون مسافات.",
      "Username: 1 to 64 English letters, digits, or . _ - with no spaces."),
  PASSWORD_MISSING("اكتب كلمة المرور.", "Type a password."),
  PASSWORD_TOO_LONG(
      "كلمة المرور طويلة جدًا. اختر كلمة أقصر.", "The password is too long. Choose a shorter one."),
  PASSWORD_INVALID(
      "لا يمكن أن تحتوي كلمة المرور على الرمزين ${ معًا. اختر كلمة أخرى.",
      "The password cannot contain ${ together. Choose another one."),
  PASSWORDS_DIFFER("كلمتا المرور غير متطابقتين.", "The two passwords are not the same."),
  ADMIN_REFUSED(
      "لم يقبل البرنامج الاسم أو كلمة المرور. اختر غيرهما.",
      "The program did not accept the username or the password. Choose others."),
  ADMIN_NEEDED(
      "لم يتم إنشاء حساب المدير، لذلك أُغلق البرنامج. عند الاستعداد، افتح البرنامج من جديد.",
      "No administrator was created, so the program was closed. When you are ready, open it"
          + " again."),

  FILE_MISSING(
      "ملف من ملفات البرنامج غير موجود. أعد تثبيت البرنامج. لن تُحذف البيانات.",
      "A program file is missing. Install the program again. The data will not be deleted."),
  FILES_DAMAGED(
      "أحد ملفات البرنامج تالف أو محجوب. أعد تثبيت البرنامج. لن تُحذف البيانات.",
      "A program file is damaged or blocked. Install the program again. The data will not be"
          + " deleted."),
  FOLDER_NOT_WRITABLE(
      "لا يستطيع البرنامج الكتابة في مجلد البيانات. تأكد من وجود مساحة فارغة على القرص، ثم"
          + " أعد التشغيل.",
      "The program cannot write to its data folder. Check that the disk has free space, then start"
          + " again."),
  PORT_TAKEN(
      "برنامج آخر يستخدم منفذًا يحتاجه هذا البرنامج. أعد تشغيل الكمبيوتر، ثم افتح البرنامج.",
      "Another program is using a port this program needs. Restart the computer, then open the"
          + " program."),
  DATABASE_FAILED(
      "لم تعمل قاعدة البيانات. أعد تشغيل الكمبيوتر، ثم افتح البرنامج. إن تكرر ذلك، أرسل مجلد"
          + " السجلات إلى الدعم.",
      "The database did not start. Restart the computer, then open the program. If it happens"
          + " again, send the logs folder to support."),
  APP_FAILED(
      "لم يعمل البرنامج. افتحه من جديد. إن تكرر ذلك، أرسل مجلد السجلات إلى الدعم.",
      "The program did not start. Open it again. If it happens again, send the logs folder to"
          + " support."),
  STOPPED_BY_ITSELF(
      "توقف البرنامج فجأة. البيانات محفوظة. افتح البرنامج من جديد. إن تكرر ذلك، أرسل مجلد"
          + " السجلات إلى الدعم.",
      "The program stopped by itself. The data is saved. Open the program again. If it happens"
          + " again, send the logs folder to support."),
  BROWSER_FAILED(
      "البرنامج يعمل، لكن تعذر فتح متصفح Edge. افتح أي متصفح واكتب هذا العنوان.",
      "The program is running, but Microsoft Edge could not be opened. Open any browser and type"
          + " this address."),
  NOT_ANSWERING(
      "البرنامج مفتوح لكنه لا يستجيب. أعد تشغيل الكمبيوتر، ثم افتح البرنامج.",
      "The program is already open but does not answer. Restart the computer, then open the"
          + " program."),
  UNEXPECTED(
      "حدث خطأ غير متوقع. افتح البرنامج من جديد. إن تكرر ذلك، أرسل مجلد السجلات إلى الدعم.",
      "Something unexpected went wrong. Open the program again. If it happens again, send the logs"
          + " folder to support.");

  private final String arabic;
  private final String english;

  Message(String arabic, String english) {
    this.arabic = arabic;
    this.english = english;
  }

  String arabic() {
    return arabic;
  }

  String english() {
    return english;
  }

  /** Both languages on one line, for a button or a menu item. */
  String label() {
    return arabic + "  |  " + english;
  }
}
