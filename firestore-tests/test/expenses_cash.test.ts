import { describe, it, before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
  type RulesTestEnvironment,
} from "@firebase/rules-unit-testing";
import { readFileSync } from "node:fs";
import { doc, setDoc, updateDoc, deleteDoc, Timestamp, serverTimestamp, writeBatch, getDoc } from "firebase/firestore";

const PROJECT_ID = "demo-egglytics-expenses-rules";
const BUSINESS_ID = "egglytics_default";
const OPERATOR_UID = "operator_1";
const ADMIN_UID = "admin_1";

let testEnv: RulesTestEnvironment;

function baseMove(uid: string) {
  return {
    fechaOperativa: "2026-11-23",
    createdAt: Timestamp.now(),
    syncedAt: serverTimestamp(),
    createdBy: uid,
  };
}

describe("Expenses, withdrawals and expenseCategories rules", () => {
  before(async () => {
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        host: "127.0.0.1",
        port: 8080,
        rules: readFileSync("../firestore.rules", "utf8"),
      },
    });
  });

  after(async () => {
    await testEnv.cleanup();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await setDoc(doc(db, `businesses/${BUSINESS_ID}`), {
        name: "Huevos Frescos",
        currency: "COP",
        timezone: "America/Bogota",
        startDate: "2026-11-01",
        active: true,
      });
      await setDoc(doc(db, `businesses/${BUSINESS_ID}/members/${OPERATOR_UID}`), {
        name: "Operador",
        email: "op@example.com",
        role: "operator",
        active: true,
        createdAt: Timestamp.now(),
      });
      await setDoc(doc(db, `businesses/${BUSINESS_ID}/members/${ADMIN_UID}`), {
        name: "Admin",
        email: "admin@example.com",
        role: "admin",
        active: true,
        createdAt: Timestamp.now(),
      });
    });
  });

  it("limits historical records to complete pre-cutoff months and locks reviewed rows", async () => {
    const admin = testEnv.authenticatedContext(ADMIN_UID).firestore();
    const op = testEnv.authenticatedContext(OPERATOR_UID).firestore();
    const root = `businesses/${BUSINESS_ID}/`;
    const audit = {updatedBy: ADMIN_UID, updatedAt: serverTimestamp()};
    const month = doc(admin, root + "notebookMonths/2026-04");
    const row = doc(admin, root + "notebookRows/a");
    const header = {...audit, reviewed:false, version:1, buckets:3, collected:54000,
      businessPaid:0, personalPaid:0, unknownPaid:0};
    const sale = {...audit, createdAt:serverTimestamp(), createdBy:ADMIN_UID, month:"2026-04",
      sale:true, label:"Ana", amount:54000, buckets:3, funding:"BUSINESS", reference:"1.1", voidReason:""};
    await assertFails(setDoc(row,sale));
    const write = writeBatch(admin);
    write.set(month,header); write.set(row,sale);
    await assertSucceeds(write.commit());
    await assertFails(setDoc(doc(admin, root+"notebookMonths/2026-11"),header));
    await assertSucceeds(getDoc(doc(op,month.path)));
    await assertFails(getDoc(doc(op,row.path)));
    await assertFails(setDoc(doc(op,month.path),header));
    await assertSucceeds(updateDoc(month,{...audit,version:2,reviewed:true}));
    const edit = writeBatch(admin);
    edit.update(month,{...audit,version:3,reviewed:false}); edit.update(row,{...audit,voidReason:"Duplicado"});
    await assertFails(edit.commit());
    await assertFails(deleteDoc(row));
  });

  it("links one payment to one lot atomically and preserves source history", async () => {
    const admin = testEnv.authenticatedContext(ADMIN_UID).firestore();
    const root = `businesses/${BUSINESS_ID}/`;
    const audit = {updatedBy:ADMIN_UID,updatedAt:serverTimestamp()};
    await setDoc(doc(admin,root+"investmentLots/one"),{...audit,name:"Primero",month:"2026-04",coop:""});
    await setDoc(doc(admin,root+"paymentMethods/cash"),{name:"Efectivo",active:true});
    const ref = doc(admin,root+"expenses/new");
    const link = doc(admin,root+"investmentLinks/expenses_new");
    const payload = {...audit,lotId:"one",source:"expenses",sourceId:"new",concept:"Aves",reason:"",active:true};
    await assertFails(setDoc(link,payload));
    const expense = {...baseMove(ADMIN_UID),amount:20000,categoryId:"__investment_purchase",methodId:"cash"};
    await assertFails(setDoc(ref,expense));
    const batch = writeBatch(admin);
    batch.set(ref,expense); batch.set(link,payload);
    await assertSucceeds(batch.commit());
    await assertFails(updateDoc(link,{...audit,lotId:"two"}));
    await assertSucceeds(updateDoc(link,{...audit,active:false,reason:"Asignación incorrecta"}));
    assert.ok((await getDoc(ref)).exists());
    await assertFails(setDoc(doc(admin,root+"investmentLinks/expenses_other"),payload));
    await assertFails(setDoc(doc(admin,root+"investmentExternal/p"),{amount:20000}));
    const external = doc(admin,root+"investmentExternal/p");
    const externalLink = doc(admin,root+"investmentLinks/investmentExternal_p");
    const personal = {createdAt:serverTimestamp(),createdBy:ADMIN_UID,fechaOperativa:"2026-11-23",
      amount:100000,concept:"Aves",funding:"PERSONAL",voidReason:""};
    await assertFails(setDoc(external,personal));
    const personalBatch = writeBatch(admin);
    personalBatch.set(external,personal);
    personalBatch.set(externalLink,{...payload,source:"investmentExternal",sourceId:"p",lotId:"__shared__"});
    await assertSucceeds(personalBatch.commit());
    await assertSucceeds(updateDoc(external,{...audit,voidReason:"Compra duplicada"}));
    await assertFails(updateDoc(external,{...audit,amount:1}));
  });

  it("allows admin to write expenseCategories and denies operator", async () => {
    const opDb = testEnv.authenticatedContext(OPERATOR_UID).firestore();
    const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();

    await assertFails(
      setDoc(doc(opDb, `businesses/${BUSINESS_ID}/expenseCategories/fuel`), {
        name: "Combustible",
        active: true,
      }),
    );
    await assertSucceeds(
      setDoc(doc(adminDb, `businesses/${BUSINESS_ID}/expenseCategories/fuel`), {
        name: "Combustible",
        active: true,
      }),
    );
  });

  it("allows active operator to create immutable expense and withdrawal, and rejects invalid amount", async () => {
    const opDb = testEnv.authenticatedContext(OPERATOR_UID).firestore();

    const expRef = doc(opDb, `businesses/${BUSINESS_ID}/expenses/exp_1`);
    await assertSucceeds(
      setDoc(expRef, {
        ...baseMove(OPERATOR_UID),
        categoryId: "fuel",
        amount: 25000,
        methodId: "cash",
        description: "Gasolina moto",
      }),
    );
    await assertFails(updateDoc(expRef, { amount: 1000 }));
    await assertFails(deleteDoc(expRef));

    const wRef = doc(opDb, `businesses/${BUSINESS_ID}/withdrawals/w_1`);
    await assertSucceeds(
      setDoc(wRef, {
        ...baseMove(OPERATOR_UID),
        amount: 50000,
        methodId: "cash",
        note: "Retiro hogar",
      }),
    );
    await assertFails(updateDoc(wRef, { amount: 1000 }));
    await assertFails(deleteDoc(wRef));

    await assertFails(
      setDoc(doc(opDb, `businesses/${BUSINESS_ID}/expenses/exp_zero`), {
        ...baseMove(OPERATOR_UID),
        categoryId: "fuel",
        amount: 0,
        methodId: "cash",
      }),
    );
  });
});
